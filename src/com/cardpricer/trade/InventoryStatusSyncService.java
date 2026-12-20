package com.cardpricer.trade;

import com.cardpricer.service.AppSettings;
import com.cardpricer.model.InventoryStatusChange;
import com.cardpricer.util.AppDataDirectory;
import com.cardpricer.util.AtomicFiles;
import org.json.JSONObject;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Exchanges immutable status operations. The shared folder never contains a live database. */
public final class InventoryStatusSyncService {
    static final String DIRECTORY="pos-inventory-status";
    private final TradeRepository repository;
    private final java.util.function.LongSupplier nanoTime;
    public InventoryStatusSyncService(TradeRepository repository) { this(repository,System::nanoTime); }
    InventoryStatusSyncService(TradeRepository repository,java.util.function.LongSupplier nanoTime) {
        this.repository=repository;this.nanoTime=nanoTime;
    }
    public record Result(int imported, int published, int errors) {}
    private record Verified(long size, FileTime modified, Object fileKey, InventoryStatusChange change) {}
    private record CacheKey(Path database, Path directory) {}
    private record Cache(long verifiedAllAt, Map<Path,Verified> files) {}
    /** A rewrite that keeps size and time is noticed at the latest after this long. */
    static final long REVERIFY_NANOS=TimeUnit.MINUTES.toNanos(10);
    /* Parsed contents of files that verified cleanly, per ledger and shared status directory. This only saves
       re-reading: every pass still compares them with this repository, so nothing here means "imported". */
    private static final Map<CacheKey,Cache> VERIFIED=new ConcurrentHashMap<>();

    public Result sync(Path sharedFolder) throws Exception {
        if (!Files.isDirectory(sharedFolder)) throw new IOException("Shared trades folder unavailable");
        Path directory=sharedFolder.resolve(DIRECTORY);
        try { Files.createDirectory(directory); }
        catch (FileAlreadyExistsException exists) { if (!Files.isDirectory(directory)) throw exists; }
        Map<UUID,InventoryStatusChange> known=new HashMap<>();
        for (var change:repository.inventoryChanges()) known.put(change.id(),change);
        Set<UUID> present=new HashSet<>();
        List<InventoryStatusChange> incoming=new ArrayList<>();
        int published=0,errors=0;
        // A walk hands over the listing's own attributes on Windows, avoiding a round trip per file.
        Map<Path,BasicFileAttributes> files=new LinkedHashMap<>();
        List<Path> unreadable=new ArrayList<>();
        Files.walkFileTree(directory,EnumSet.of(FileVisitOption.FOLLOW_LINKS),1,new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path file,BasicFileAttributes attributes) {
                if (isStatusDocument(file)) files.put(file,attributes);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFileFailed(Path file,IOException failure) throws IOException {
                if (file.equals(directory)) throw failure;
                if (isStatusDocument(file)) unreadable.add(file);
                return FileVisitResult.CONTINUE;
            }
        });
        errors+=unreadable.size();
        CacheKey key=new CacheKey(repository.database(),directory.toAbsolutePath());
        Cache cache=VERIFIED.get(key);
        long now=nanoTime.getAsLong();
        boolean full=cache==null || now-cache.verifiedAllAt()>=REVERIFY_NANOS;
        Map<Path,Verified> previous=full ? Map.of() : cache.files();
        Map<Path,Verified> verified=new HashMap<>();
        for (var entry:files.entrySet()) {
            Path file=entry.getKey();BasicFileAttributes attributes=entry.getValue();
            Verified cached=previous.get(file);
            boolean unchanged=cached!=null && cached.size()==attributes.size()
                    && cached.modified().equals(attributes.lastModifiedTime())
                    && Objects.equals(cached.fileKey(),attributes.fileKey());
            InventoryStatusChange change;
            try {
                change=unchanged ? cached.change() : read(file);
                if (!file.getFileName().toString().equals(change.id()+".json"))
                    throw new IOException("Status filename does not match its ID");
                var existing=known.get(change.id());
                if (existing!=null && !existing.equals(change)) throw new IOException("Conflicting status contents");
            } catch (IOException | RuntimeException invalid) {
                InventoryStatusChange own=known.get(idOf(file));
                if (own!=null && repair(file,own)) { published++;present.add(own.id()); }
                else errors++;
                continue;
            }
            if (!known.containsKey(change.id())) incoming.add(change);
            known.put(change.id(),change);present.add(change.id());
            verified.put(file,unchanged ? cached : new Verified(attributes.size(),attributes.lastModifiedTime(),attributes.fileKey(),change));
        }
        VERIFIED.put(key,new Cache(full ? now : cache.verifiedAllAt(),verified));
        // All reads are finished, so the write transaction never waits on the network.
        int imported=repository.importInventoryChanges(incoming);
        // Reload so a checkbox changed during the read phase can be published in this pass.
        for (var change:repository.inventoryChanges()) {
            if (present.contains(change.id())) continue;
            try { publish(directory,change);published++; }
            catch (IOException | RuntimeException failure) { errors++; }
        }
        return new Result(imported,published,errors);
    }

    private static boolean isStatusDocument(Path file) { return file.getFileName().toString().endsWith(".json"); }

    private static UUID idOf(Path file) {
        String name=file.getFileName().toString();
        try { return UUID.fromString(name.substring(0,name.length()-5)); }
        catch (IllegalArgumentException other) { return null; }
    }
    /** Replaces a damaged copy of a change this ledger holds. Anything that parses is left for review. */
    private static boolean repair(Path file,InventoryStatusChange own) {
        if (!file.getFileName().toString().equals(own.id()+".json")) return false;
        try {
            if (Files.size(file)>16_384) return false;
            try { new JSONObject(Files.readString(file,StandardCharsets.UTF_8));return false; }
            catch (java.nio.charset.CharacterCodingException | org.json.JSONException damaged) {
                AtomicFiles.write(file,own.toJson().toString(2));return true;
            }
        } catch (IOException unavailable) { return false; }
    }

    private static InventoryStatusChange read(Path file) throws IOException {
        if (Files.size(file)>16_384) throw new IOException("POS status document is too large");
        return InventoryStatusChange.fromJson(new JSONObject(Files.readString(file,StandardCharsets.UTF_8)));
    }

    private static void publish(Path directory,InventoryStatusChange change) throws IOException {
        Path destination=directory.resolve(change.id()+".json");
        if (Files.exists(destination)) {
            if (!read(destination).equals(change)) throw new IOException("Conflicting shared POS status");
            return;
        }
        Path staged=Files.createTempFile(directory,".pos-status-",".tmp");
        try {
            try (FileChannel channel=FileChannel.open(staged,StandardOpenOption.WRITE)) {
                ByteBuffer bytes=StandardCharsets.UTF_8.encode(change.toJson().toString(2));
                while(bytes.hasRemaining()) channel.write(bytes);
                channel.force(true);
            }
            try { Files.move(staged,destination); }
            catch (FileAlreadyExistsException race) {
                if (!read(destination).equals(change)) throw new IOException("Conflicting shared POS status",race);
            }
        } finally { Files.deleteIfExists(staged); }
    }

    private static final ScheduledExecutorService EXECUTOR=Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread=new Thread(r,"pos-status-sync");thread.setDaemon(true);return thread;
    });
    private static final AtomicBoolean STARTED=new AtomicBoolean();
    private static final AtomicBoolean QUEUED=new AtomicBoolean();
    private static final AtomicBoolean RESYNC_REQUESTED=new AtomicBoolean();
    private static final AtomicLong GENERATION=new AtomicLong();
    private static volatile String status="POS status: saved locally";

    /** Application lifetime polling also retries offline changes while History is closed. */
    public static void start() {
        if (STARTED.compareAndSet(false,true)) EXECUTOR.scheduleWithFixedDelay(
                InventoryStatusSyncService::requestSync,0,15,TimeUnit.SECONDS);
    }

    public static void requestSync() {
        if (!QUEUED.compareAndSet(false,true)) { RESYNC_REQUESTED.set(true);return; }
        status="POS status: syncing...";
        EXECUTOR.execute(() -> {
            try {
                String shared=AppSettings.sharedTradesFolder();
                var repository=new TradeRepository(AppDataDirectory.root().toPath().resolve("ledger/trades.sqlite"));
                var deleted=new TradeDeletionService(repository,AppDataDirectory.trades().toPath(),
                        shared==null || shared.isBlank() ? null : Path.of(shared)).sync();
                if (shared==null || shared.isBlank()) { status="POS status: local only (no shared folder)";return; }
                status="POS status: syncing...";
                Result result=new InventoryStatusSyncService(repository).sync(Path.of(shared));
                if (result.imported()>0) GENERATION.incrementAndGet();
                status=result.errors()==0 ? "POS status: synced with shared folder"
                        : "POS status: "+result.errors()+" shared update(s) need retry or review";
                if(deleted.pending()>0) status+="; trade deletions pending";
                if(!deleted.unreadable().isEmpty()) status+="; unreadable deletion record(s): "+String.join(", ",deleted.unreadable());
            } catch (Exception failure) {
                status="POS status: saved locally; network sync pending";
            } finally {
                QUEUED.set(false);
                if (RESYNC_REQUESTED.getAndSet(false)) requestSync();
            }
        });
    }

    public static String status() { return status; }
    public static long generation() { return GENERATION.get(); }
}
