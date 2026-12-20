package com.cardpricer.trade;

import com.cardpricer.service.SharedFileLock;
import com.cardpricer.model.TradeRecord;
import com.cardpricer.util.AtomicFiles;
import org.json.JSONObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static com.cardpricer.trade.TradeDeletionStore.Deletion;

/** Deletions win over export retries and are retried across offline workstations. */
public final class TradeDeletionService {
    static final Object LOCAL_LOCK=new Object();
    static final String DIRECTORY=".trade-deletions";
    private final TradeRepository repository;
    private final TradeDeletionStore store;
    private final Path local,shared;
    public TradeDeletionService(TradeRepository repository,Path local,Path shared) {
        this.repository=repository;store=new TradeDeletionStore(repository);
        this.local=local.toAbsolutePath().normalize();this.shared=shared==null ? null : shared.toAbsolutePath().normalize();
    }
    /** {@code unreadable} names shared deletion records that were skipped; they are also counted as pending. */
    public record Result(int pending,List<String> unreadable) {}
    interface Operation<T> { T run() throws Exception; }

    /** Serialize shared file publication with deletion, including between separate workstations. */
    static <T> T withSharedLock(Path shared,Operation<T> operation) throws Exception {
        return withSharedLock(shared,java.time.Duration.ZERO,operation);
    }
    /** As above, but waits up to {@code wait} for the holder. Only for background threads. */
    static <T> T withSharedLock(Path shared,java.time.Duration wait,Operation<T> operation) throws Exception {
        if(!Files.isDirectory(shared)) throw new IOException("Shared trades folder unavailable");
        Path directory=shared.resolve(DIRECTORY);Files.createDirectories(directory);
        try(var lock=SharedFileLock.acquire(directory.resolve("files.lock"),wait)) {
            if(lock==null) throw new IOException("Shared trade files are busy; retry shortly");
            return operation.run();
        }
    }
    private static String hash(String text) { return AtomicFiles.hash(text.getBytes(StandardCharsets.UTF_8)); }
    private static Path marker(Path shared,String key) { return shared.resolve(DIRECTORY).resolve(hash(key)+".json"); }
    static boolean isSharedDeleted(Path shared,String key,String name) throws IOException {
        if(key!=null && Files.exists(marker(shared,key))) return true;
        return name!=null && Files.exists(shared.resolve(DIRECTORY).resolve("files").resolve(hash(name.toLowerCase(Locale.ROOT))));
    }
    private static List<Deletion> readShared(Path shared,Collection<String> unreadable) throws IOException {
        Path directory=shared.resolve(DIRECTORY);
        if(Files.notExists(directory)) return List.of();
        var result=new ArrayList<Deletion>();
        try(var files=Files.newDirectoryStream(directory,"*.json")) {
            for(Path file:files) {
                try {
                    var deletion=Deletion.parse(Files.readString(file));
                    if(!file.getFileName().equals(marker(shared,deletion.key()).getFileName())) throw new IOException("Deletion filename does not match its trade");
                    result.add(deletion);
                } catch(NoSuchFileException gone) { /* Removed while listing. */ }
                // One bad record must not hold back the rest. Its existence still blocks publication of that trade.
                catch(IOException | RuntimeException invalid) { unreadable.add(file.getFileName().toString()); }
            }
        }
        return result;
    }
    static void addCompanions(Set<String> names,String name) {
        TradeDeletionStore.validateName(name);
        names.add(name);
        String stem=name.substring(0,name.lastIndexOf('.'));
        for(String extension:List.of(".csv",".txt",".json",".pdf")) names.add(stem+extension);
    }
    private static Path child(Path directory,String name) {
        TradeDeletionStore.validateName(name);
        Path root=directory.toAbsolutePath().normalize(),file=root.resolve(name).normalize();
        if(!root.equals(file.getParent())) throw new IllegalArgumentException("Trade file is outside its folder");
        return file;
    }

    public Result delete(TradeRecord record) throws Exception {
        var names=new TreeSet<String>();addCompanions(names,Path.of(record.filename).getFileName().toString());
        return delete(new Deletion(record.historyKey(),names));
    }
    public Result deleteFile(Path file) throws Exception {
        file=file.toAbsolutePath().normalize();
        if(!local.equals(file.getParent()) && (shared==null || !shared.equals(file.getParent())))
            throw new IOException("This is not a trade file in the configured trades folders");
        String name=file.getFileName().toString();
        var names=new TreeSet<String>();addCompanions(names,name);
        UUID id=repository.tradeForOutput(name);
        String stem=name.substring(0,name.lastIndexOf('.'));
        if(id==null) {
            Path json=file.resolveSibling(stem+".json");
            if(Files.isRegularFile(json)) try { id=UUID.fromString(new JSONObject(Files.readString(json)).getString("id")); }
            catch(IOException | RuntimeException invalid) { /* Bad exports still need to be deletable. */ }
        }
        if(id==null) {
            Path receipt=file.resolveSibling(stem+".txt");
            if(Files.isRegularFile(receipt)) try { id=TradeHistoryService.readReceipt(receipt).record().tradeId; }
            catch(IOException invalid) { /* Deletion must not require a readable receipt. */ }
        }
        if(id==null && shared!=null && Files.isDirectory(shared.resolve(SharedTradeService.DIRECTORY))) {
            try(var documents=Files.newDirectoryStream(shared.resolve(SharedTradeService.DIRECTORY),"*.json")) {
                for(Path document:documents) try {
                    var json=new JSONObject(Files.readString(document));
                    if(documentNames(json).contains(name)) { id=UUID.fromString(json.getString("id"));break; }
                } catch(IOException | RuntimeException invalid) { /* Preserve unrelated malformed documents. */ }
            } catch(IOException unavailable) { /* Queue deletion using the identity available locally. */ }
        }
        return delete(new Deletion(id==null ? "receipt:"+stem+".txt" : "trade:"+id,names));
    }
    private Result delete(Deletion deletion) throws Exception {
        String folder=shared==null ? "" : shared.toString();
        if(deletion.tradeId()!=null) {
            String bound=repository.sharedSource(deletion.tradeId());
            if(!bound.isBlank()) {
                if(shared!=null && !Path.of(bound).toAbsolutePath().normalize().equals(shared))
                    throw new IOException("Restore this trade's Shared Trades Folder in Preferences before deleting it");
                folder=bound;
            }
        }
        store.record(deletion,folder); // Commit intent before removing any files.
        return sync();
    }

    /** Called before exports and periodically even when the Trade panel is closed. */
    public Result sync() throws Exception {
        boolean sharedIsLocal=shared!=null && shared.equals(local);
        int pending=sharedIsLocal ? 0 : cleanupLocal();
        List<TradeDeletionStore.Saved> saved=store.all();
        var unreadable=new ArrayList<String>();
        if(shared==null) return new Result(pending+(int)saved.stream().filter(s->!s.sharedFolder().isBlank()).count(),unreadable);
        try {
            pending+=withSharedLock(shared,()->{
                for(var deletion:readShared(shared,unreadable)) store.record(deletion,shared.toString());
                int failures=unreadable.size();
                for(var entry:store.all()) {
                    if(!entry.sharedFolder().isBlank() && !Path.of(entry.sharedFolder()).equals(shared)) continue;
                    var deletion=entry.deletion();
                    Path marker=marker(shared,deletion.key());
                    boolean damaged=Files.exists(marker) && isUnparseable(marker);
                    if(deletion.tradeId()!=null && (damaged || !Files.exists(marker))) deletion=discoverOlderExports(shared,deletion);
                    Path document=deletion.tradeId()==null ? null : SharedTradeService.documentPath(shared,deletion.tradeId());
                    boolean keepDocument=false;
                    if(document!=null && Files.isRegularFile(document)) {
                        // One bad document must not hold back the other deletions; continue with the known identity.
                        try {
                            var json=new JSONObject(Files.readString(document));
                            if(deletion.tradeId().toString().equals(json.getString("id")))
                                deletion=deletion.merge(new Deletion(deletion.key(),documentNames(json)));
                            else keepDocument=true; // It describes another trade: leave its names and history alone.
                        } catch(java.nio.charset.CharacterCodingException | RuntimeException invalid) { /* Delete a malformed saved trade using its known identity and files. */ }
                        catch(IOException unavailable) {
                            // It may name more exports once readable or repaired, so keep it and retry.
                            keepDocument=true;failures++;
                        }
                    }
                    deletion=store.record(deletion,shared.toString());
                    String text=deletion.json().toString();
                    if(damaged || !Files.exists(marker)) AtomicFiles.write(marker,text);
                    else try {
                        if(!Deletion.parse(Files.readString(marker)).equals(deletion)) AtomicFiles.write(marker,text);
                    } catch(IOException | RuntimeException preserved) { /* Unreadable or from a newer version: leave it. */ }
                    Path fileMarkers=shared.resolve(DIRECTORY).resolve("files");Files.createDirectories(fileMarkers);
                    for(String name:deletion.files()) {
                        Path blocked=fileMarkers.resolve(hash(name.toLowerCase(Locale.ROOT)));
                        if(!Files.exists(blocked)) AtomicFiles.write(blocked,"");
                    }
                    failures+=removeFiles(shared,deletion,keepDocument);
                }
                return failures;
            });
        } catch(IOException failure) {
            // The intent is durable locally; subsequent background passes retry publication/cleanup.
            pending++;
        }
        return new Result(pending+(sharedIsLocal ? 0 : cleanupLocal()),List.copyOf(unreadable));
    }
    /** True only for a damaged copy whose content was read and is not a JSON document at all. */
    private static boolean isUnparseable(Path file) {
        try { new JSONObject(Files.readString(file));return false; }
        catch(java.nio.charset.CharacterCodingException | org.json.JSONException damaged) { return true; }
        catch(IOException unavailable) { return false; }
    }
    private int cleanupLocal() throws Exception {
        synchronized(LOCAL_LOCK) {
            int pending=0;
            for(var entry:store.all()) {
                var deletion=entry.deletion();
                Path document=deletion.tradeId()==null ? null : SharedTradeService.documentPath(local,deletion.tradeId());
                if(document!=null && Files.isRegularFile(document)) try {
                    var json=new JSONObject(Files.readString(document));
                    if(deletion.tradeId().toString().equals(json.getString("id")))
                        deletion=store.record(deletion.merge(new Deletion(deletion.key(),documentNames(json))),entry.sharedFolder());
                } catch(IOException | RuntimeException invalid) { /* Known files can still be removed. */ }
                pending+=removeFiles(local,deletion,false);
            }
            return pending;
        }
    }
    private static Set<String> documentNames(JSONObject document) {
        var names=new TreeSet<String>();
        for(Object version:document.getJSONArray("versions")) for(Object output:((JSONObject)version).getJSONArray("outputs"))
            addCompanions(names,((JSONObject)output).getString("name"));
        return names;
    }
    /** Older exports can have several revisions without a .trade-revisions document. */
    private static Deletion discoverOlderExports(Path directory,Deletion deletion) throws IOException {
        var names=new TreeSet<>(deletion.files());
        try(var files=Files.newDirectoryStream(directory)) {
            for(Path file:files) {
                String name=file.getFileName().toString();
                if(!Files.isRegularFile(file) || !(name.endsWith(".json") || name.endsWith(".txt"))) continue;
                try {
                    String id=name.endsWith(".json") ? new JSONObject(Files.readString(file)).optString("id")
                            : Objects.toString(TradeHistoryService.readReceipt(file).record().tradeId,"");
                    if(deletion.tradeId().toString().equals(id)) addCompanions(names,name);
                } catch(IOException | RuntimeException invalid) { /* Unrelated corrupt files must not block deletion. */ }
            }
        }
        return new Deletion(deletion.key(),names);
    }
    private static int removeFiles(Path directory,Deletion deletion,boolean keepDocument) {
        int pending=0;
        for(String name:deletion.files()) try { Files.deleteIfExists(child(directory,name)); } catch(IOException failure) { pending++; }
        if(!keepDocument && deletion.tradeId()!=null) try { Files.deleteIfExists(SharedTradeService.documentPath(directory,deletion.tradeId())); }
        catch(IOException failure) { pending++; }
        return pending;
    }
    public Set<String> deletedFileNames() throws Exception { return Set.copyOf(store.snapshot().files()); }
    public void copyToLocal(Path source) throws Exception {
        if(shared==null || !source.toAbsolutePath().normalize().getParent().equals(shared)) throw new IOException("Not a file in the shared trades folder");
        withSharedLock(shared,()->{
            synchronized(LOCAL_LOCK) {
                String name=source.getFileName().toString();
                if(store.contains("",name) || isSharedDeleted(shared,null,name)) throw new IOException("This trade was deleted");
                Files.createDirectories(local);
                Files.copy(source,child(local,name),StandardCopyOption.REPLACE_EXISTING);
            }
            return null;
        });
    }
}
