package com.cardpricer.service;

import com.cardpricer.util.AppDataDirectory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.*;

/** Runs against the isolated test data directory and in-memory preferences set up by surefire. */
class TradeReceivingExportServiceTest {
    private static final String KEY = "shared.trades.folder";

    @TempDir Path shared;
    private final Preferences preferences = Preferences.userRoot().node("/com/cardpricer/gui/panel");
    private final String stem = "sync-test-" + UUID.randomUUID();
    private Path local;
    private String previous;

    @BeforeEach
    void useTemporarySharedFolder() throws Exception {
        assertNotNull(System.getProperty("cardpricer.dataDir"), "never run against real user data");
        assertTrue(preferences.getClass().getName().contains("MemoryPreferencesFactory"), "never touch real preferences");
        waitUntilIdle();
        local = AppDataDirectory.trades().toPath();
        previous = preferences.get(KEY, null);
        preferences.put(KEY, shared.toString());
    }

    @AfterEach
    void restore() throws Exception {
        waitUntilIdle();
        if (previous == null) preferences.remove(KEY);
        else preferences.put(KEY, previous);
        try (var files = Files.list(local)) {
            for (Path file : files.filter(p -> p.getFileName().toString().startsWith(stem)).toList()) Files.delete(file);
        }
        Path database = AppDataDirectory.root().toPath().resolve("ledger/trades.sqlite");
        if (!Files.exists(database)) return;
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database);
             var tables = connection.getMetaData().getTables(null, null, "sync_jobs", null)) {
            if (!tables.next()) return;   // no test has queued a copy yet
            try (var delete = connection.prepareStatement("DELETE FROM sync_jobs WHERE source LIKE ?")) {
                delete.setString(1, "%" + stem + "%");
                delete.executeUpdate();
            }
        }
    }

    /** The service has no completion signal, so read its private queue flags. */
    private static boolean flag(Class<?> owner, String name) throws ReflectiveOperationException {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return ((AtomicBoolean) field.get(null)).get();
    }

    private static void waitUntilIdle() throws Exception {
        long deadline = System.nanoTime() + 30_000_000_000L;
        while (flag(TradeReceivingExportService.class, "SYNC_RUNNING") || flag(InventoryStatusSyncService.class, "QUEUED")) {
            assertTrue(System.nanoTime() < deadline, "background sync did not finish");
            Thread.sleep(10);
        }
    }

    private static String sync(boolean force) throws Exception {
        waitUntilIdle();
        if (force) TradeReceivingExportService.syncMissingToSharedFolder(true);
        else TradeReceivingExportService.syncMissingToSharedFolder();
        waitUntilIdle();
        return TradeReceivingExportService.getSharedSyncStatus();
    }

    private Path localFile(String suffix, String content) throws IOException {
        return Files.writeString(local.resolve(stem + suffix), content);
    }

    @Test
    void withoutASharedFolderTradesStayLocal() throws Exception {
        preferences.put(KEY, "  ");
        localFile(".csv", "rows");
        assertEquals("saved locally", sync(false));
        assertFalse(Files.exists(shared.resolve(stem + ".csv")));
    }

    @Test
    void copiesTradeOutputsAndNothingElse() throws Exception {
        String[] copied = {".csv", ".TXT", ".json", ".pdf"};
        for (String suffix : copied) localFile(suffix, "content of " + suffix);
        localFile(".tmp", "partial");

        sync(false);

        for (String suffix : copied)
            assertEquals("content of " + suffix, Files.readString(shared.resolve(stem + suffix)));
        assertFalse(Files.exists(shared.resolve(stem + ".tmp")));
    }

    @Test
    void neverOverwritesADifferentSharedFileUntilAForcedRetryFindsItGone() throws Exception {
        localFile(".csv", "local rows");
        Path destination = Files.writeString(shared.resolve(stem + ".csv"), "someone else's rows");

        String status = sync(false);
        assertTrue(status.endsWith(" output(s) pending sync or in conflict"), status);
        assertEquals("someone else's rows", Files.readString(destination));

        Files.delete(destination);
        sync(false);
        assertFalse(Files.exists(destination), "a conflict waits for an explicit retry");

        sync(true);
        assertEquals("local rows", Files.readString(destination));
    }

    @Test
    void anUnreachableSharedFolderLeavesOutputsPending() throws Exception {
        Path missing = shared.resolve("offline");
        preferences.put(KEY, missing.toString());
        localFile(".csv", "rows");

        String status = sync(false);

        assertTrue(status.contains("pending sync"), status);
        assertFalse(Files.exists(missing));
    }
}
