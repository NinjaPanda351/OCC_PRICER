package com.cardpricer.service;

import com.cardpricer.util.AppVersion;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.util.function.Consumer;

/**
 * Checks GitHub Releases for a newer version of OCC Card Pricer on a daemon thread
 * so it never blocks the UI at startup. The UI decides how to present the result.
 */
public class UpdateCheckService {
    private static final System.Logger LOG = System.getLogger(UpdateCheckService.class.getName());

    private static final String API_URL =
            "https://api.github.com/repos/" + AppVersion.GITHUB_OWNER
            + "/" + AppVersion.GITHUB_REPO + "/releases/latest";

    public static final String RELEASES_PAGE =
            "https://github.com/" + AppVersion.GITHUB_OWNER
            + "/" + AppVersion.GITHUB_REPO + "/releases/latest";

    /** A newer release; {@code installer} is null where only the releases page can be offered. */
    public record Available(String version, UpdateInstaller.Installer installer) {}

    /**
     * Starts the update check on a background daemon thread.
     *
     * @param onUpdateAvailable called on the check thread (not the EDT) when a newer version is found
     */
    public static void checkAsync(Consumer<Available> onUpdateAvailable) {
        Thread thread = new Thread(() -> {
            try {
                JSONObject release = fetchLatestRelease();
                String latestTag = release.getString("tag_name");

                String latestVersion = latestTag.startsWith("v")
                        ? latestTag.substring(1)
                        : latestTag;

                if (isNewer(latestVersion, AppVersion.CURRENT)) {
                    UpdateInstaller.Installer installer = UpdateInstaller.isSupported()
                            ? UpdateInstaller.find(release, latestVersion).orElse(null) : null;
                    onUpdateAvailable.accept(new Available(latestVersion, installer));
                }
            } catch (Exception e) {
                // Update check is best-effort: log and carry on without a banner
                LOG.log(System.Logger.Level.WARNING, "Update check failed", e);
            }
        }, "update-check-thread");
        thread.setDaemon(true);
        thread.start();
    }

    /** Fetches the latest release, including its assets, from the GitHub API. */
    private static JSONObject fetchLatestRelease() throws Exception {
        URL url = new URI(API_URL).toURL();
        URLConnection conn = url.openConnection();
        conn.setConnectTimeout(5_000);
        conn.setReadTimeout(5_000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "OCC-Card-Pricer/" + AppVersion.CURRENT);

        try (InputStream in = conn.getInputStream()) {
            return new JSONObject(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    /**
     * Compares two semantic-version strings (major.minor.patch).
     *
     * @return {@code true} if {@code candidate} is strictly newer than {@code current}
     */
    static boolean isNewer(String candidate, String current) {
        try { return com.cardpricer.util.VersionNumber.parse(candidate).compareTo(com.cardpricer.util.VersionNumber.parse(current))>0; }
        catch (IllegalArgumentException e) { return false; }
    }
}
