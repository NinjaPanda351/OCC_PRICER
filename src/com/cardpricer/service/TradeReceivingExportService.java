package com.cardpricer.service;

import java.nio.file.Files;
import java.nio.file.Path;

/** Queues the background copy of local trade files to the shared folder. */
public final class TradeReceivingExportService {
    private TradeReceivingExportService() {}

    // Dedicated daemon thread for all shared-folder I/O so it never blocks the EDT.
    private static final java.util.concurrent.ExecutorService SHARED_FOLDER_EXECUTOR =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "shared-folder-copy");
                t.setDaemon(true);
                return t;
            });

    /**
     * Queues a background sync of any local trade files not yet present (or smaller than
     * the local copy) in the shared folder.  Returns immediately — safe to call on the EDT
     * at startup.  Useful for catching files that were missed when the network was down.
     */
    public static void syncMissingToSharedFolder() { syncMissingToSharedFolder(false); }
    private static final java.util.concurrent.atomic.AtomicBoolean SYNC_RUNNING = new java.util.concurrent.atomic.AtomicBoolean();
    private static final java.util.concurrent.atomic.AtomicBoolean FORCE_RETRY = new java.util.concurrent.atomic.AtomicBoolean();
    public static void syncMissingToSharedFolder(boolean force) {
        InventoryStatusSyncService.requestSync();
        String shared=java.util.prefs.Preferences.userRoot().node("/com/cardpricer/gui/panel").get("shared.trades.folder", "");
        if (shared.isBlank()) { sharedSyncStatus="saved locally"; return; }
        if (force) FORCE_RETRY.set(true);
        if (!SYNC_RUNNING.compareAndSet(false,true)) return;
        sharedSyncStatus="pending sync";
        SHARED_FOLDER_EXECUTOR.submit(() -> {
            try {
                Path local=com.cardpricer.util.AppDataDirectory.trades().toPath();
                var repository=TradeHistoryService.repository(local.toString());
                int deletionPending=new TradeDeletionService(repository,local,Path.of(shared)).sync().pending();
                var sync=new SharedFolderSyncService(com.cardpricer.util.AppDataDirectory.root().toPath().resolve("ledger/trades.sqlite"));
                try (var files=Files.list(local)) {
                    for (Path file:files.filter(Files::isRegularFile).filter(p->p.getFileName().toString().matches("(?i).+\\.(csv|txt|json|pdf)")).toList())
                        sync.enqueue(file,Path.of(shared).resolve(file.getFileName()));
                }
                int pending=deletionPending+sync.retry(FORCE_RETRY.getAndSet(false));
                pending+=SharedTradeService.retrySharedOutputs(Path.of(shared));
                sharedSyncStatus=pending==0 ? "synced" : pending+" output(s) pending sync or in conflict";
            } catch (Exception e) { sharedSyncStatus="pending sync: "+e.getMessage(); }
            finally { SYNC_RUNNING.set(false); }
        });
    }
    private static volatile String sharedSyncStatus="saved locally";
    public static String getSharedSyncStatus() { return sharedSyncStatus; }
}
