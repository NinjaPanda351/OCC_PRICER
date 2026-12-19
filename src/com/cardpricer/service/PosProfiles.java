package com.cardpricer.service;

import com.cardpricer.util.AppDataDirectory;
import com.cardpricer.util.AtomicFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Loads, saves and holds the active {@link PosProfile}. A missing file means the built-in OCC profile.
 * Every save is a new version; earlier versions are kept beside the file for review and rollback.
 */
public final class PosProfiles {
    private static final System.Logger LOG = System.getLogger(PosProfiles.class.getName());
    private static volatile PosProfile active;

    private PosProfiles() {}

    public static Path defaultFile() {
        return AppDataDirectory.config().toPath().resolve("pos-profile.json");
    }

    /** The profile every new export uses. An unreadable saved profile falls back to OCC and is logged. */
    public static PosProfile active() {
        PosProfile profile = active;
        if (profile == null) {
            synchronized (PosProfiles.class) {
                if (active == null) {
                    try { active = load(defaultFile()); }
                    catch (IOException | RuntimeException e) {
                        LOG.log(System.Logger.Level.WARNING, "POS profile unreadable; using OCC defaults: " + e.getMessage());
                        active = PosProfile.OCC;
                    }
                }
                profile = active;
            }
        }
        return profile;
    }

    public static void activate(PosProfile profile) {
        active = java.util.Objects.requireNonNull(profile);
    }

    public static PosProfile load(Path file) throws IOException {
        if (!Files.exists(file)) return PosProfile.OCC;
        try {
            return PosProfile.fromJson(new JSONObject(Files.readString(file)));
        } catch (JSONException | IllegalArgumentException e) {
            throw new IOException("Saved POS profile is invalid: " + e.getMessage(), e);
        }
    }

    /**
     * Saves {@code edited} as the next version after {@code expectedVersion}, keeping the one it replaces.
     * Rejects the save when the file moved on since the editor loaded it. Returns the saved profile.
     */
    public static synchronized PosProfile save(Path file, PosProfile edited, int expectedVersion) throws IOException {
        PosProfile current = load(file);
        if (current.version() != expectedVersion)
            throw new IOException("The POS profile changed to version " + current.version() + ". Reload before saving.");
        // Even the built-in defaults are archived on the first save, so every version can be reviewed.
        AtomicFiles.write(historyFile(file, current.version()), current.toJson().toString(2));
        PosProfile saved = edited.withVersion(current.version() + 1);
        AtomicFiles.write(file, saved.toJson().toString(2));
        return saved;
    }

    /** Saved earlier versions, oldest first. */
    public static List<PosProfile> history(Path file) throws IOException {
        Path folder = file.resolveSibling(file.getFileName() + ".history");
        List<PosProfile> versions = new ArrayList<>();
        if (!Files.isDirectory(folder)) return versions;
        try (var files = Files.list(folder)) {
            for (Path path : files.filter(p -> p.getFileName().toString().endsWith(".json")).toList())
                versions.add(load(path));
        }
        versions.sort(java.util.Comparator.comparingInt(PosProfile::version));
        return versions;
    }

    private static Path historyFile(Path file, int version) {
        return file.resolveSibling(file.getFileName() + ".history").resolve("v" + version + ".json");
    }
}
