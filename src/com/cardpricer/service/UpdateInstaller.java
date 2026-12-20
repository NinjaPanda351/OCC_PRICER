package com.cardpricer.service;

import com.cardpricer.util.AppDataDirectory;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Downloads a release's Windows installer, verifies it against the SHA-256 GitHub
 * publishes for the asset, and runs it after this process has exited.
 */
public final class UpdateInstaller {

    /** The installer attached to a release. */
    public record Installer(String name, URI url, String sha256, long size) {}

    /**
     * Waits for the app (and its launcher) to exit, installs, then reopens the app.
     * Values arrive through the environment so no path is ever parsed as script text.
     * Keep this free of double quotes: it travels as one Windows command-line argument.
     */
    static final String SCRIPT = String.join("; ",
            "$ids = $env:OCC_WAIT_PIDS -split ','",
            "Wait-Process -Id $ids -ErrorAction SilentlyContinue",
            "$q = [char]34",
            "$run = Start-Process msiexec.exe -Wait -PassThru -ArgumentList '/i', ($q + $env:OCC_MSI + $q), '/passive', '/norestart'",
            "$app = Join-Path $env:LOCALAPPDATA 'OCC Card Pricer\\OCC Card Pricer.exe'",
            "if (($run.ExitCode -notin 0, 3010) -or -not (Test-Path -LiteralPath $app)) { $app = $env:OCC_APP }",
            "Start-Process -FilePath $app");

    /** True only for the packaged Windows app; a jar run from an IDE has nothing to replace. */
    public static boolean isSupported() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")
                && System.getProperty("jpackage.app-path") != null;
    }

    /**
     * Finds this version's installer in a GitHub "latest release" response. An asset
     * without a published SHA-256, or served from anywhere but github.com, is ignored.
     */
    static Optional<Installer> find(JSONObject release, String version) {
        String expected = "OCC_Card_Pricer_V" + version + ".msi";
        var assets = release.optJSONArray("assets");
        if (assets == null) return Optional.empty();
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if (!expected.equals(asset.optString("name"))) continue;
            String digest = asset.optString("digest");
            String url = asset.optString("browser_download_url");
            if (!digest.matches("sha256:[0-9a-fA-F]{64}") || !url.startsWith("https://github.com/")) break;
            return Optional.of(new Installer(expected, URI.create(url),
                    digest.substring("sha256:".length()), asset.optLong("size")));
        }
        return Optional.empty();
    }

    /** Downloads into the app data directory and returns the verified file. */
    public static Path download(Installer installer) throws IOException, InterruptedException {
        var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(10)).build();
        var request = HttpRequest.newBuilder(installer.url()).timeout(Duration.ofMinutes(10)).build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200)
                throw new IOException("Download failed with HTTP " + response.statusCode());
            return save(body, installer, AppDataDirectory.root().toPath().resolve("updates"));
        }
    }

    /** Writes to a temporary file and only gives it the installer's name once the hash matches. */
    static Path save(InputStream body, Installer installer, Path directory) throws IOException {
        Files.createDirectories(directory);
        Path partial = Files.createTempFile(directory, "download-", ".part");
        try {
            Files.copy(body, partial, StandardCopyOption.REPLACE_EXISTING);
            MessageDigest digest;
            try { digest = MessageDigest.getInstance("SHA-256"); }
            catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
            try (InputStream in = Files.newInputStream(partial)) {
                byte[] buffer = new byte[65_536];
                for (int read; (read = in.read(buffer)) >= 0; ) digest.update(buffer, 0, read);
            }
            if (!HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(installer.sha256()))
                throw new IOException("The downloaded installer is incomplete or altered. Try again.");
            return Files.move(partial, directory.resolve(installer.name()), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(partial);
        }
    }

    /** True when another window of this installed app is open and would hold its files. */
    public static boolean otherInstanceRunning() {
        Optional<String> app = Optional.ofNullable(System.getProperty("jpackage.app-path"));
        List<Long> own = ownProcessIds();
        return app.isPresent() && ProcessHandle.allProcesses().anyMatch(process ->
                !own.contains(process.pid())
                        && process.info().command().map(app.get()::equalsIgnoreCase).orElse(false));
    }

    /** This JVM, plus the jpackage launcher that started it when there is one. */
    private static List<Long> ownProcessIds() {
        ProcessHandle current = ProcessHandle.current();
        String app = System.getProperty("jpackage.app-path", "");
        return current.parent()
                .filter(parent -> parent.info().command().map(app::equalsIgnoreCase).orElse(false))
                .map(parent -> List.of(current.pid(), parent.pid()))
                .orElse(List.of(current.pid()));
    }

    /** Starts the helper that installs once this app exits. The caller must then exit. */
    public static void installAfterExit(Path msi) throws IOException {
        var builder = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
                "-WindowStyle", "Hidden", "-Command", SCRIPT);
        builder.environment().put("OCC_WAIT_PIDS", String.join(",",
                ownProcessIds().stream().map(String::valueOf).toList()));
        builder.environment().put("OCC_MSI", msi.toAbsolutePath().toString());
        builder.environment().put("OCC_APP", System.getProperty("jpackage.app-path"));
        // The working directory must be outside the install folder being replaced.
        builder.directory(msi.toAbsolutePath().getParent().toFile());
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.start();
    }

    private UpdateInstaller() {}
}
