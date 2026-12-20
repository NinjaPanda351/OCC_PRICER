package com.cardpricer.util;

import java.io.File;

/**
 * Resolves the persistent user-data directory for the application.
 *
 * <p>On Windows the root is {@code %APPDATA%\OCC_Trade_Pricer\}; on other platforms
 * it falls back to {@code ~/.occ_trade_pricer/}.  This keeps user data completely
 * separate from the app-image folder, so extracting a new release ZIP never
 * touches trades, prices, or inventory files.
 *
 * <p>On each launch, any {@code data/} folder found beside the JAR is migrated to
 * the new location. Each file is copied once: those recorded in the migration
 * manifest are skipped, so deleting a migrated file does not bring it back.
 */
public class AppDataDirectory {
    private static final System.Logger LOG = System.getLogger(AppDataDirectory.class.getName());

    private static final String APP_NAME = "OCC_Trade_Pricer";

    // Resolved once at class-load time
    private static final File ROOT = resolveRoot();

    // -------------------------------------------------------------------------
    // Public accessors
    // -------------------------------------------------------------------------

    /** Returns the root user-data directory, creating it if absent. */
    public static File root()          { return ROOT; }
    /** Returns the {@code trades} subdirectory, creating it if absent. */
    public static File trades()        { return subdir("trades"); }
    /** Returns the {@code prices} subdirectory, creating it if absent. */
    public static File prices()        { return subdir("prices"); }
    /** Returns the {@code inventory} subdirectory, creating it if absent. */
    public static File inventory()     { return subdir("inventory"); }
    /** Returns the {@code combined_files} subdirectory, creating it if absent. */
    public static File combinedFiles() { return subdir("combined_files"); }
    /** Returns the {@code cache} subdirectory, creating it if absent. */
    public static File cache()         { return subdir("cache"); }
    /** Returns the {@code config} subdirectory, creating it if absent. */
    public static File config()        { return subdir("config"); }

    /** Returns the absolute path string for the {@code trades} sub-folder. */
    public static String tradesPath()        { return trades().getAbsolutePath(); }
    /** Returns the absolute path string for the {@code prices} sub-folder. */
    public static String pricesPath()        { return prices().getAbsolutePath(); }
    /** Returns the absolute path string for the {@code inventory} sub-folder. */
    public static String inventoryPath()     { return inventory().getAbsolutePath(); }
    /** Returns the absolute path string for the {@code combined_files} sub-folder. */
    public static String combinedFilesPath() { return combinedFiles().getAbsolutePath(); }

    // -------------------------------------------------------------------------
    // Internals
    // -------------------------------------------------------------------------

    private static File resolveRoot() {
        String override=System.getProperty("cardpricer.dataDir");
        if (override!=null) { File isolated=new File(override); isolated.mkdirs(); return isolated; }
        File root;
        String appData = System.getenv("APPDATA");
        if (appData != null && !appData.isBlank()) {
            root = new File(appData, APP_NAME);
        } else {
            root = new File(System.getProperty("user.home"), "." + APP_NAME.toLowerCase());
        }
        root.mkdirs();
        migrateIfNeeded(root);
        return root;
    }

    private static File subdir(String name) {
        File dir = new File(ROOT, name);
        dir.mkdirs();
        return dir;
    }

    /**
     * If an old {@code data/} directory exists beside the application JAR, copies
     * across the files not yet migrated (see {@link DataMigration}).
     * Silently ignores any errors — migration is best-effort.
     */
    private static void migrateIfNeeded(File newRoot) {
        try {
            // Locate old data/ dir relative to the JAR
            java.net.URL loc = AppDataDirectory.class
                    .getProtectionDomain().getCodeSource().getLocation();
            File base = new File(loc.toURI());
            if (!base.isDirectory()) base = base.getParentFile();
            File oldData = new File(base, "data");
            if (!oldData.exists() || !oldData.isDirectory()) return;

            DataMigration.migrate(oldData.toPath(),newRoot.toPath());
        } catch (Exception failure) {
            // Legacy trade file names contain customer names, so keep the type and stack but drop the message.
            Exception redacted = new Exception(failure.getClass().getName());
            redacted.setStackTrace(failure.getStackTrace());
            LOG.log(System.Logger.Level.WARNING, "Legacy data migration incomplete; originals retained", redacted);
        }
    }
}
