package com.cardpricer.pricing;

import com.cardpricer.service.ProviderRequests;
import com.cardpricer.model.Card;
import com.cardpricer.util.AppDataDirectory;
import com.cardpricer.util.AtomicFiles;
import org.json.JSONObject;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * TCGplayer's price for each condition (NM, LP, MP, HP, DMG) of an English card, from TCGTracking's per-set
 * {@code /skus} files, which re-host TCGplayer's own market prices. A set is downloaded the first time one of its cards
 * needs a condition price, cached for about a day, and read from disk afterwards. Lookups never block: a set that has
 * not arrived yet answers with a reason and starts loading.
 */
public final class TcgConditionPrices {
    private static final System.Logger LOG = System.getLogger(TcgConditionPrices.class.getName());
    static final String BASE = "https://openapi.tcgtracking.com/v1/1";
    private static final Duration MAX_AGE = Duration.ofHours(20), RETRY = Duration.ofMinutes(10);
    private static TcgConditionPrices instance;

    /** Listing count for a SKU whose file gives a price but no count (some sets never report one). */
    public static final int UNKNOWN = -1;
    /** One condition of one finish; {@code market} may be null when nothing is listed. */
    public record Sku(String condition, String variant, BigDecimal market, BigDecimal low, BigDecimal high, int listings) {}
    /** Either a price or the reason there is none. */
    public record Lookup(Sku sku, String problem) {
        public boolean found() { return sku != null; }
    }
    /** {@code byScryfall} maps a Scryfall card id to TCGplayer's {@code {normal, etched}} product ids. */
    private record SetData(Map<Long, List<Sku>> products, Map<String, long[]> byScryfall, Instant loadedAt) {}

    private final Path directory;
    private final Function<String, String> fetch;
    private final ExecutorService loader = Executors.newFixedThreadPool(2, task -> {
        Thread thread = new Thread(task, "tcg-condition-prices");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<Integer, SetData> sets = new ConcurrentHashMap<>();
    private final Set<Integer> loading = ConcurrentHashMap.newKeySet();
    private final Map<Integer, Instant> failedAt = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    private volatile Map<String, Integer> setIds;
    private volatile Instant setIdsLoadedAt = Instant.EPOCH;
    private volatile boolean loadingSetIds;
    private volatile Instant setIdsFailedAt = Instant.EPOCH;

    TcgConditionPrices(Path directory, Function<String, String> fetch) { this.directory = directory; this.fetch = fetch; }

    public static synchronized TcgConditionPrices shared() {
        if (instance == null) instance = new TcgConditionPrices(AppDataDirectory.cache().toPath().resolve("tcg-skus"), TcgConditionPrices::download);
        return instance;
    }

    /** Called (on a background thread) whenever a set finishes loading. */
    public void onLoaded(Runnable listener) { listeners.add(listener); }
    public void removeListener(Runnable listener) { listeners.remove(listener); }

    /** Starts loading the card's set so a later condition change finds it ready. Does nothing if the card has no provider or TCGplayer id. */
    public void prefetch(Card card) {
        if (card == null) return;
        String provider = card.getProviderId();
        if (!card.getTcgplayerId().isEmpty() || provider != null && !provider.isEmpty()) find(card, "", "LP");
    }

    /** The English price of this card, finish and condition, or why there is none. */
    public Lookup find(Card card, String finish, String condition) {
        var ids = setIds;
        if (ids == null || stale(setIdsLoadedAt)) {
            loadSetIds();
            if (ids == null) return new Lookup(null, setIdsFailedAt.isAfter(Instant.now().minus(RETRY)) ? "TCGplayer prices are unavailable right now" : "TCGplayer prices are still loading");
        }
        Integer set = ids.get(card.getSetCode().toUpperCase(Locale.ROOT));
        if (set == null) return new Lookup(null, "TCGplayer has no set matching " + card.getSetCode().toUpperCase(Locale.ROOT));
        var data = sets.get(set);
        if (data == null || stale(data.loadedAt())) {
            load(set);
            if (data == null) return new Lookup(null, failedAt.containsKey(set) ? "TCGplayer prices are unavailable right now" : "TCGplayer prices are still loading");
        }
        boolean etched = "E".equalsIgnoreCase(finish);
        Long product = productId(card, etched, data);
        if (product == null) return new Lookup(null, "TCGplayer has no product matching this printing");
        String wanted = "F".equalsIgnoreCase(finish) || "S".equalsIgnoreCase(finish) || etched ? "foil" : "normal";
        for (Sku sku : data.products().getOrDefault(product, List.of())) {
            if (!sku.condition().equalsIgnoreCase(condition)) continue;
            String variant = sku.variant().toLowerCase(Locale.ROOT);
            if (variant.contains(wanted) || etched && variant.equals("etched"))
                return sku.market() == null ? new Lookup(null, "TCGplayer has no " + condition.toUpperCase(Locale.ROOT) + " listings") : new Lookup(sku, null);
        }
        return new Lookup(null, "TCGplayer has no " + condition.toUpperCase(Locale.ROOT) + " price for this printing");
    }

    /** The id the catalog saved, else TCGplayer's own record of which product is this Scryfall card. */
    private static Long productId(Card card, boolean etched, SetData data) {
        String saved = etched ? card.getTcgplayerEtchedId() : card.getTcgplayerId();
        if (!saved.isEmpty()) { try { return Long.parseLong(saved); } catch (NumberFormatException bad) { /* fall through to the lookup */ } }
        long[] pair = data.byScryfall().get(card.getProviderId());
        long id = pair == null ? 0 : etched ? pair[1] : pair[0];
        return id == 0 ? null : id;
    }

    private static boolean stale(Instant at) { return at.isBefore(Instant.now().minus(MAX_AGE)); }

    // ── Loading ───────────────────────────────────────────────────────────────

    private void loadSetIds() {
        synchronized (this) {
            if (loadingSetIds || setIdsFailedAt.isAfter(Instant.now().minus(RETRY))) return;
            loadingSetIds = true;
        }
        loader.execute(() -> {
            try {
                Path file = directory.resolve("sets.json");
                String text = freshFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
                if (text == null) {
                    try { text = fetch.apply(BASE + "/sets");Files.createDirectories(directory);AtomicFiles.write(file, text); }
                    catch (RuntimeException | IOException failure) { if (Files.exists(file)) text = Files.readString(file, StandardCharsets.UTF_8);else throw failure; }
                }
                setIds = parseSetIds(text);
                setIdsLoadedAt = Instant.now();
            } catch (Exception | LinkageError failure) {
                setIdsFailedAt = Instant.now();
                LOG.log(System.Logger.Level.WARNING, "TCGplayer set list failed", failure);
            } finally { loadingSetIds = false; }
            if (setIds != null) notifyLoaded();
        });
    }

    private void load(int set) {
        var failed = failedAt.get(set);
        if (failed != null && failed.isAfter(Instant.now().minus(RETRY))) return;
        if (!loading.add(set)) return;
        loader.execute(() -> {
            try {
                Path file = directory.resolve(set + ".tsv");
                SetData data = null;
                Path idFile = directory.resolve(set + ".ids.tsv");
                boolean retryLater = false; // stale or partial data is served, but the download is tried again
                if (freshFile(file) && Files.exists(idFile)) data = new SetData(readCache(file), readIds(idFile), Files.getLastModifiedTime(file).toInstant());
                if (data == null) {
                    try {
                        var products = parseSkus(fetch.apply(BASE + "/sets/" + set + "/skus"));
                        Map<String, long[]> byScryfall;
                        try { byScryfall = parseProductIds(fetch.apply(BASE + "/sets/" + set + "/cards")); }
                        catch (RuntimeException failure) {
                            byScryfall = readIds(idFile); // still price cards whose ids the catalog saved
                            retryLater = !Files.exists(idFile);
                        }
                        Files.createDirectories(directory);
                        if (!retryLater) AtomicFiles.write(idFile, writeIds(byScryfall)); // a missing id file marks the set incomplete
                        AtomicFiles.write(file, writeCache(products));
                        data = new SetData(products, byScryfall, retryLater ? Instant.EPOCH : Instant.now());
                    } catch (RuntimeException | IOException failure) {
                        if (!Files.exists(file)) throw failure;
                        data = new SetData(readCache(file), readIds(idFile), // old data beats none
                                Files.exists(idFile) ? Files.getLastModifiedTime(file).toInstant() : Instant.EPOCH);
                        retryLater = true;
                    }
                }
                if (retryLater) failedAt.put(set, Instant.now()); // throttles the reload that stale data asks for
                else failedAt.remove(set);
                sets.put(set, data);
            } catch (Exception | LinkageError failure) {
                failedAt.put(set, Instant.now());
                LOG.log(System.Logger.Level.WARNING, "TCGplayer prices for set " + set + " failed", failure);
            } finally { loading.remove(set); }
            if (sets.containsKey(set)) notifyLoaded();
        });
    }

    private void notifyLoaded() { for (var listener : listeners) { try { listener.run(); } catch (RuntimeException ignored) {} } }

    private static boolean freshFile(Path file) throws IOException {
        return Files.exists(file) && Files.getLastModifiedTime(file).toInstant().isAfter(Instant.now().minus(MAX_AGE));
    }

    // ── Formats ───────────────────────────────────────────────────────────────

    static Map<String, Integer> parseSetIds(String json) {
        var ids = new HashMap<String, Integer>();
        var sets = new JSONObject(json).optJSONArray("sets");
        if (sets != null) for (int i = 0; i < sets.length(); i++) {
            var set = sets.getJSONObject(i);
            String abbreviation = set.optString("abbreviation", "");
            if (!abbreviation.isBlank() && set.has("id")) ids.putIfAbsent(abbreviation.toUpperCase(Locale.ROOT), set.getInt("id"));
        }
        if (ids.isEmpty()) throw new IllegalStateException("TCGplayer set list is empty");
        return Map.copyOf(ids);
    }

    /** English SKUs only: {@code {"products": {"32656": {"310749": {"cnd": "NM", "var": "Normal", "lng": "EN", "mkt": 1.73, "low": .., "hi": .., "cnt": 25}}}}}. */
    static Map<Long, List<Sku>> parseSkus(String json) {
        var products = new HashMap<Long, List<Sku>>();
        var all = new JSONObject(json).optJSONObject("products");
        if (all == null) throw new IllegalStateException("TCGplayer set has no products");
        for (String product : all.keySet()) {
            var skus = new ArrayList<Sku>();
            var group = all.getJSONObject(product);
            for (String id : group.keySet()) {
                var sku = group.getJSONObject(id);
                if (!"EN".equalsIgnoreCase(sku.optString("lng", "EN"))) continue;
                skus.add(new Sku(sku.optString("cnd", ""), sku.optString("var", ""), price(sku, "mkt"), price(sku, "low"), price(sku, "hi"), sku.optInt("cnt", UNKNOWN)));
            }
            if (!skus.isEmpty()) products.put(Long.parseLong(product), List.copyOf(skus));
        }
        return products;
    }

    private static BigDecimal price(JSONObject sku, String key) {
        if (!sku.has(key) || sku.isNull(key)) return null;
        var value = new BigDecimal(sku.get(key).toString());
        return value.signum() > 0 ? value : null;
    }

    /** {@code {"products":[{"id":6883,"name":"Gaea's Cradle","scryfall_id":"25b0..."}, ...]}}: etched products are named "(Foil Etched)". */
    static Map<String, long[]> parseProductIds(String json) {
        var byScryfall = new HashMap<String, long[]>();
        var products = new JSONObject(json).optJSONArray("products");
        if (products == null) throw new IllegalStateException("TCGplayer set has no card list");
        for (int i = 0; i < products.length(); i++) {
            var product = products.getJSONObject(i);
            String scryfall = product.optString("scryfall_id", "");
            if (scryfall.isBlank() || !product.has("id")) continue;
            boolean etched = product.optString("name", "").toLowerCase(Locale.ROOT).contains("etched");
            long[] pair = byScryfall.computeIfAbsent(scryfall, k -> new long[2]);
            int slot = etched ? 1 : 0;
            if (pair[slot] == 0) pair[slot] = product.getLong("id");
        }
        return byScryfall;
    }

    private static String writeIds(Map<String, long[]> ids) {
        var text = new StringBuilder();
        ids.forEach((scryfall, pair) -> text.append(scryfall).append('\t').append(pair[0]).append('\t').append(pair[1]).append('\n'));
        return text.toString();
    }

    private static Map<String, long[]> readIds(Path file) throws IOException {
        var ids = new HashMap<String, long[]>();
        if (!Files.exists(file)) return ids;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String[] part = line.split("\t");
            if (part.length == 3) ids.put(part[0], new long[]{Long.parseLong(part[1]), Long.parseLong(part[2])});
        }
        return ids;
    }

    private static String writeCache(Map<Long, List<Sku>> products) {
        var text = new StringBuilder();
        for (var entry : products.entrySet()) for (Sku sku : entry.getValue())
            text.append(entry.getKey()).append('\t').append(sku.condition()).append('\t').append(sku.variant()).append('\t')
                    .append(sku.market() == null ? "" : sku.market().toPlainString()).append('\t')
                    .append(sku.low() == null ? "" : sku.low().toPlainString()).append('\t')
                    .append(sku.high() == null ? "" : sku.high().toPlainString()).append('\t').append(sku.listings()).append('\n');
        return text.toString();
    }

    private static Map<Long, List<Sku>> readCache(Path file) throws IOException {
        var products = new HashMap<Long, List<Sku>>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String[] part = line.split("\t", -1);
            if (part.length < 7) continue;
            products.computeIfAbsent(Long.parseLong(part[0]), k -> new ArrayList<>()).add(new Sku(part[1], part[2],
                    part[3].isEmpty() ? null : new BigDecimal(part[3]), part[4].isEmpty() ? null : new BigDecimal(part[4]),
                    part[5].isEmpty() ? null : new BigDecimal(part[5]), Integer.parseInt(part[6])));
        }
        return products;
    }

    /** Makes a set available without the network, for tests. */
    void use(int set, Map<Long, List<Sku>> products) { use(set, products, Map.of()); }
    void use(int set, Map<Long, List<Sku>> products, Map<String, long[]> byScryfall) { sets.put(set, new SetData(products, byScryfall, Instant.now())); }
    void useSetIds(Map<String, Integer> ids) { setIds = ids;setIdsLoadedAt = Instant.now(); }

    private static String download(String url) {
        try {
            HttpURLConnection connection = ProviderRequests.open(url);
            try {
                if (connection.getResponseCode() != 200) throw new IOException("HTTP " + connection.getResponseCode());
                try (InputStream in = connection.getInputStream()) { return new String(in.readNBytes(64 * 1024 * 1024), StandardCharsets.UTF_8); }
            } finally { connection.disconnect(); }
        } catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }
}
