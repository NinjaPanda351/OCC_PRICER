package com.cardpricer.trade;

import com.cardpricer.pricing.RateConfigurationRepository;
import com.cardpricer.service.SharedFileLock;
import com.cardpricer.model.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.json.JSONObject;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

/** Failures found by stress testing the ledger, the trades folders and the shared folder. */
class StorageRobustnessTest {
    @TempDir Path temp;

    private Path trades(String station) throws Exception { return Files.createDirectories(temp.resolve(station).resolve("trades")); }
    private TradeRepository repo(String station) throws Exception { return TradeHistoryService.repository(trades(station).toString()); }
    private Path shared() throws Exception { return Files.createDirectories(temp.resolve("shared")); }
    private static TradeDraft corrected(TradeDraft o,String customer) {
        return new TradeDraft(o.id(),o.revision()+1,o.trader(),customer,o.identification(),o.checkNumber(),o.payment(),
                o.credit(),o.check(),o.lines(),o.quotedAt(),o.rateRevision());
    }
    /** Approves a trade on station A and publishes its exports to the shared folder. */
    private TradeDraft exported() throws Exception {
        var draft=TradeRepositoryTest.draft("TST");
        new TradeApplicationService(repo("A"),trades("A")).finalizeTrade(draft);
        try(var files=Files.list(trades("A"))) { for(Path file:files.toList()) Files.copy(file,shared().resolve(file.getFileName())); }
        return draft;
    }
    private static String receipt(String customer) {
        return "Customer Name: "+customer+"\nTrader Name: Staff\nPayment Method: Check\nTotal Value: $24.00\nTotal Cards: 3\n";
    }
    private static long count(TradeRepository repo,String table) throws Exception {
        try(var c=repo.connect();var s=c.createStatement();var rows=s.executeQuery("SELECT COUNT(*) FROM "+table)) { return rows.getLong(1); }
    }
    private static void posix() { assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix")); }

    // 1. In-process lock contention

    public static final class LockProbe {
        public static void main(String[] args) throws Exception {
            try(var channel=FileChannel.open(Path.of(args[0]),StandardOpenOption.WRITE)) { System.exit(channel.tryLock()==null ? 3 : 0); }
        }
    }
    private static int probe(Path lock) throws Exception {
        var child=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),
                "-cp",System.getProperty("java.class.path"),LockProbe.class.getName(),lock.toString()).inheritIO().start();
        assertTrue(child.waitFor(30,TimeUnit.SECONDS));return child.exitValue();
    }

    @Test void aRefusedThreadDoesNotReleaseTheSharedFolderLockEvenThroughAnAlias() throws Exception {
        Path shared=shared(),alias=temp.resolve("alias");
        try { Files.createSymbolicLink(alias,shared); }
        catch(IOException | UnsupportedOperationException unsupported) { alias=shared; }
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        try(var executor=Executors.newSingleThreadExecutor()) {
            var holder=executor.submit(()->TradeDeletionService.withSharedLock(shared,()->{
                entered.countDown();release.await();return null;
            }));
            try {
                assertTrue(entered.await(10,TimeUnit.SECONDS));
                for(Path path:List.of(shared,alias)) {
                    assertThrows(IOException.class,()->TradeDeletionService.withSharedLock(path,()->null));
                    assertEquals(3,probe(shared.resolve(TradeDeletionService.DIRECTORY).resolve("files.lock")),
                            "Another process must still be refused");
                }
            } finally { release.countDown(); }
            holder.get(10,TimeUnit.SECONDS);
        }
        assertEquals("free",TradeDeletionService.withSharedLock(shared,()->"free"));
    }

    @Test void rateConfigurationRespectsALockHeldByAnotherThread() throws Exception {
        Path shared=shared().resolve("buy_rates.json"),local=temp.resolve("rates.json");
        var repository=new RateConfigurationRepository(local);
        var saved=repository.save("",new JSONObject("{\"rules\":[{\"thresholdMin\":0,\"creditRate\":0.5,\"checkRate\":0.4}]}"));
        Path sharedLock=shared.resolveSibling("buy_rates.json.lock");
        try(var held=SharedFileLock.tryAcquire(sharedLock);var executor=Executors.newSingleThreadExecutor()) {
            assertTrue(executor.submit(()->repository.sync(shared)).get(10,TimeUnit.SECONDS).contains("busy"));
            assertEquals(3,probe(sharedLock),"Another process must still be refused");
            var review=repository.review(shared);
            var refused=assertThrows(ExecutionException.class,()->executor.submit(()->{
                repository.resolve(review,RateConfigurationRepository.Choice.LOCAL);return null;
            }).get(10,TimeUnit.SECONDS));
            assertInstanceOf(IOException.class,refused.getCause());
            assertEquals(3,probe(sharedLock),"Another process must still be refused");
        }
        try(var executor=Executors.newSingleThreadExecutor()) {
            Future<JSONObject> waiting;
            try(var held=SharedFileLock.tryAcquire(local.resolveSibling("rates.json.lock"))) {
                waiting=executor.submit(()->repository.save(saved.getString("revision"),saved));
                assertThrows(TimeoutException.class,()->waiting.get(200,TimeUnit.MILLISECONDS));
            }
            assertNotEquals(saved.getString("revision"),waiting.get(10,TimeUnit.SECONDS).getString("revision"));
        }
    }

    @Test void aRefusedThreadDoesNotReleaseAPerTradeLock() throws Exception {
        var original=exported();
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        var holding=new SharedTradeService(repo("B"),trades("B"),shared(),"Staff","B",point->{
            if(point.equals("beforeSharedCommit")) {
                entered.countDown();
                try { release.await(); } catch(InterruptedException stopped) { throw new IllegalStateException(stopped); }
            }
        });
        try(var executor=Executors.newSingleThreadExecutor()) {
            var saving=executor.submit(()->holding.update(corrected(original,"First"),1));
            try {
                assertTrue(entered.await(10,TimeUnit.SECONDS));
                var error=assertThrows(IOException.class,()->new SharedTradeService(repo("C"),trades("C"),shared())
                        .update(corrected(original,"Second"),1));
                assertTrue(error.getMessage().contains("Another workstation"),error.getMessage());
                assertEquals(3,probe(shared().resolve(SharedTradeService.DIRECTORY).resolve(original.id()+".lock")));
            } finally { release.countDown(); }
            assertEquals(0,saving.get(10,TimeUnit.SECONDS));
        }
    }

    // 2. Ledger write contention

    @Test void approvalsAndCorrectionsSurviveContinuousBackgroundWrites() throws Exception {
        var repository=repo("A");Path outputs=trades("A");
        var record=new TradeRecord(temp.resolve("other.txt").toString(),LocalDateTime.now(),"c","t","Check",BigDecimal.ONE,1);
        var done=new AtomicBoolean();var background=new ConcurrentLinkedQueue<Exception>();
        var writer=new Thread(()->{
            while(!done.get()) try { repository.setInventoried(record,true);Thread.sleep(1); }
            catch(Exception failure) { background.add(failure); }
        });
        writer.start();
        try {
            var service=new TradeApplicationService(repository,outputs);
            for(int i=0;i<150;i++) {
                var draft=TradeRepositoryTest.draft("TST");
                assertEquals(0,service.finalizeTrade(draft));
                assertEquals(0,service.updateTrade(corrected(draft,"Corrected"),1));
            }
        } finally { done.set(true);writer.join(); }
        assertEquals(List.of(),List.copyOf(background));
        assertEquals(150,count(repository,"trades"));
    }

    // 3. Unreadable and vanishing receipts

    @Test void oneUnreadableReceiptIsReportedAndTheRestAreIndexed() throws Exception {
        Path local=trades("A");
        Files.writeString(local.resolve("good.txt"),receipt("Good"));
        Path changing=local.resolve("changing.txt");Files.writeString(changing,receipt("Saved earlier"));
        var session=new TradeHistoryService.Session(local.toString(),"");
        assertEquals(2,session.refresh().records().size());
        // A previously indexed file that becomes unreadable keeps its entry.
        Files.write(changing,"Customer Name: Jos\u00e9\n".getBytes(StandardCharsets.ISO_8859_1));
        Files.write(local.resolve("latin1.txt"),"Customer Name: Ren\u00e9e\n".getBytes(StandardCharsets.ISO_8859_1));
        Files.writeString(local.resolve("fraction.txt"),receipt("Odd").replace("$24.00","$1.005"));
        Files.writeString(local.resolve("new.txt"),receipt("New"));
        var expected=new ArrayList<>(List.of("changing.txt","latin1.txt","fraction.txt"));
        try { Files.createSymbolicLink(local.resolve("loop.txt"),local.resolve("loop.txt"));expected.add("loop.txt"); }
        catch(IOException | UnsupportedOperationException unsupported) { /* Windows without link rights. */ }

        var snapshot=session.refresh();
        assertEquals(Set.of("Good","Saved earlier","New"),
                new HashSet<>(snapshot.records().stream().map(r->r.customerName).toList()));
        assertTrue(snapshot.notice().contains("Skipped "+expected.size()+" unreadable"),snapshot.notice());
        assertTrue(snapshot.notice().contains("changing.txt"),snapshot.notice());
        assertEquals(3,count(repo("A"),"history_entries"));

        Files.writeString(changing,receipt("Repaired"));
        assertTrue(session.refresh().records().stream().anyMatch(r->r.customerName.equals("Repaired")));
    }

    @Test void aReceiptWithoutReadPermissionDoesNotBlockTheSharedFolder() throws Exception {
        posix();
        Path shared=shared(),locked=shared.resolve("locked.txt");
        Files.writeString(shared.resolve("good.txt"),receipt("Good"));Files.writeString(locked,receipt("Locked"));
        Files.setPosixFilePermissions(locked,Set.of());
        assumeFalse(Files.isReadable(locked));
        var snapshot=new TradeHistoryService.Session(trades("A").toString(),shared.toString()).refresh();
        assertEquals(1,snapshot.records().size());
        assertTrue(snapshot.notice().contains("locked.txt"),snapshot.notice());
    }

    @Test void aFileThatVanishesDuringAScanIsNotAFailure() throws Exception {
        Path local=trades("A");
        Files.writeString(local.resolve("stays.txt"),receipt("Stays"));
        Files.writeString(local.resolve("goes.txt"),receipt("Goes"));
        var repository=repo("A");var index=new HistoryIndex(repository);
        index.scan(local,"receipt",Set.of(),false,path->{
            if(path.getFileName().toString().equals("goes.txt")) Files.delete(path);
            return TradeHistoryService.readReceipt(path);
        });
        assertEquals(1,index.entries(HistoryIndex.scope(local),"receipt").size());
    }

    // 4. One bad file among the shared records

    private Path damagedMarker(Path shared,String name,String content) throws Exception {
        Path file=Files.createDirectories(shared.resolve(TradeDeletionService.DIRECTORY)).resolve(name);
        Files.writeString(file,content);return file;
    }

    @Test void aCorruptDeletionMarkerDoesNotBlockOtherDeletions() throws Exception {
        var draft=exported();
        var record=repo("A").history(trades("A")).getFirst();
        assertEquals(0,new TradeDeletionService(repo("A"),trades("A"),shared()).delete(record).pending());
        Path garbage=damagedMarker(shared(),"garbage.json","{");

        var session=new TradeHistoryService.Session(trades("B").toString(),shared().toString());
        var snapshot=session.refresh();
        assertTrue(new TradeDeletionStore(repo("B")).snapshot().keys().contains("trade:"+draft.id()));
        assertTrue(snapshot.notice().contains("garbage.json"),snapshot.notice());
        assertEquals("{",Files.readString(garbage));
    }

    @Test void aDamagedMarkerForAKnownDeletionIsRewrittenAndNeverAllowsTheTradeBack() throws Exception {
        var draft=exported();
        var record=repo("A").history(trades("A")).getFirst();
        var deletions=new TradeDeletionService(repo("A"),trades("A"),shared());
        assertEquals(0,deletions.delete(record).pending());
        Path marker;
        try(var files=Files.newDirectoryStream(shared().resolve(TradeDeletionService.DIRECTORY),"*.json")) { marker=files.iterator().next(); }
        String original=Files.readString(marker);Files.writeString(marker,"{\"schema\":1,");
        assertTrue(TradeDeletionService.isSharedDeleted(shared(),"trade:"+draft.id(),null));
        deletions.sync();
        assertEquals(original,Files.readString(marker));
        assertEquals(0,deletions.sync().pending());
        // A marker written by a newer application is left untouched.
        String newer=original.replace("\"schema\":1","\"schema\":2");Files.writeString(marker,newer);
        deletions.sync();assertEquals(newer,Files.readString(marker));
    }

    @Test void unrelatedUnreadableSharedJsonDoesNotBlockACorrection() throws Exception {
        var draft=exported();
        Files.writeString(shared().resolve("notes.json"),"{oops");
        Files.write(shared().resolve("latin1.json"),"{\"a\":\"\u00e9\"}".getBytes(StandardCharsets.ISO_8859_1));
        Files.writeString(shared().resolve("2020-01-01_00-00-00 - X - Y - 0123456789ab.json"),"");
        var service=new SharedTradeService(repo("B"),trades("B"),shared());
        assertEquals(0,service.update(corrected(draft,"Corrected"),1));
        var notice=new TradeHistoryService.Session(trades("B").toString(),shared().toString()).refreshIndex();
        assertTrue(notice.contains("notes.json"),notice);
        assertEquals("{oops",Files.readString(shared().resolve("notes.json")));
    }

    @Test void anUnreadableFileThatMayBelongToTheTradeStillBlocksTheCorrection() throws Exception {
        var draft=exported();
        String id=draft.id().toString(),stem=TradeApplicationService.outputPrefix(draft,false);
        var service=new SharedTradeService(repo("B"),trades("B"),shared());
        for(var suspect:Map.of(
                "trade_"+id+"_copy.json","{",
                "copy "+id.replace("-","").substring(0,12)+".json","{",
                "renamed.json","{\"id\":\""+id+"\",",
                stem+".json","").entrySet()) {
            Path file=shared().resolve(suspect.getKey());
            byte[] before=Files.exists(file) ? Files.readAllBytes(file) : null;
            Files.writeString(file,suspect.getValue());
            assertThrows(IOException.class,()->service.update(corrected(draft,"No"),1),suspect.getKey());
            if(before==null) Files.delete(file); else Files.write(file,before);
        }
        // An older export with neither identity in its name: its receipt identifies it.
        Files.writeString(shared().resolve("old-export.json"),"{");
        Files.writeString(shared().resolve("old-export.txt"),"Trade ID: "+id+"\n");
        assertThrows(IOException.class,()->service.update(corrected(draft,"No"),1));
    }

    // 5 and 6. Shared status files

    private static InventoryStatusChange change() {
        return new InventoryStatusChange(UUID.randomUUID(),"receipt:r.txt",0,1,true,Instant.parse("2026-01-01T00:00:00Z"));
    }
    private Path statusFile(InventoryStatusChange change) throws Exception {
        return Files.createDirectories(shared().resolve(InventoryStatusSyncService.DIRECTORY)).resolve(change.id()+".json");
    }

    @Test void aPartialStatusFileForAKnownChangeIsRepaired() throws Exception {
        var repository=repo("A");
        for(byte[] damaged:new byte[][]{"{\"schema\":1,\"id\":".getBytes(),new byte[0],{(byte)0xff,(byte)0xfe,0}}) {
            var change=change();repository.importInventoryChange(change);
            Path file=statusFile(change);Files.write(file,damaged);
            var service=new InventoryStatusSyncService(repository);
            assertEquals(0,service.sync(shared()).errors());
            assertEquals(change,InventoryStatusChange.fromJson(new JSONObject(Files.readString(file))));
            assertEquals(new InventoryStatusSyncService.Result(0,0,0),service.sync(shared()));
        }
    }

    @Test void anotherLedgerDoesNotInheritVerifiedContents() throws Exception {
        var change=change();Path file=statusFile(change);
        Files.writeString(file,change.toJson().toString(2));
        new InventoryStatusSyncService(repo("A")).sync(shared());
        var modified=Files.getLastModifiedTime(file);
        Files.writeString(file,"x".repeat((int)Files.size(file)));Files.setLastModifiedTime(file,modified);
        var result=new InventoryStatusSyncService(repo("B")).sync(shared());
        assertEquals(0,result.imported());assertEquals(1,result.errors());
    }

    @Test void aRewriteKeepingSizeAndTimeIsNoticedByThePeriodicFullCheck() throws Exception {
        var clock=new AtomicLong();var repository=repo("A");
        var service=new InventoryStatusSyncService(repository,clock::get);
        var change=change();Path file=statusFile(change);
        Files.writeString(file,change.toJson().toString(2));
        service.sync(shared());
        var modified=Files.getLastModifiedTime(file);
        Files.writeString(file,"x".repeat((int)Files.size(file)));Files.setLastModifiedTime(file,modified);
        clock.set(InventoryStatusSyncService.REVERIFY_NANOS-1);
        assertEquals(new InventoryStatusSyncService.Result(0,0,0),service.sync(shared()));
        clock.set(InventoryStatusSyncService.REVERIFY_NANOS);
        service.sync(shared());
        assertEquals(change,InventoryStatusChange.fromJson(new JSONObject(Files.readString(file))),"Detected and repaired");
    }

    // 7. Temporary files left by a killed process

    @Test void onlyOldAbandonedTemporaryFilesAreRemoved() throws Exception {
        Path local=trades("A");
        var old=FileTime.from(Instant.now().minus(Duration.ofDays(2)));
        Path abandoned=local.resolve(".pending-123456.tmp"),recent=local.resolve(".pending-654321.tmp"),other=local.resolve("keep.tmp");
        for(Path file:List.of(abandoned,recent,other)) Files.writeString(file,"partial");
        Files.setLastModifiedTime(abandoned,old);Files.setLastModifiedTime(other,old);
        new TradeHistoryService.Session(local.toString(),"").refresh();
        assertFalse(Files.exists(abandoned));assertTrue(Files.exists(recent));assertTrue(Files.exists(other));
    }
}
