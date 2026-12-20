package com.cardpricer.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A sync starts two background jobs on the same shared folder, so the copy queue meets a held lock. */
class SharedFolderSyncLockTest {
    @TempDir Path temp;

    @Test void aBrieflyHeldFolderLockDelaysTheCopyInsteadOfDeferringIt() throws Exception {
        Path shared = Files.createDirectories(temp.resolve("shared"));
        Path source = Files.writeString(temp.resolve("trade.csv"), "rows");
        var sync = new SharedFolderSyncService(temp.resolve("ledger.sqlite"));
        sync.enqueue(source, shared.resolve("trade.csv"));
        var held = new CountDownLatch(1);
        try (var other = Executors.newSingleThreadExecutor()) {
            var holder = other.submit(() -> TradeDeletionService.withSharedLock(shared, () -> {
                held.countDown();
                Thread.sleep(300);
                return null;
            }));
            held.await();

            assertEquals(0, sync.retry(false));
            holder.get();
        }
        assertEquals("rows", Files.readString(shared.resolve("trade.csv")));
    }
}
