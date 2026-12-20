package com.cardpricer.pricing;

import com.cardpricer.service.ProviderRequests;
import com.cardpricer.model.Card;
import com.cardpricer.util.AppDataDirectory;
import com.cardpricer.util.AtomicFiles;
import com.cardpricer.util.SecretLair;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.math.BigDecimal;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Card Kingdom retail prices, used where Scryfall has none or its price is not trusted
 * (Secret Lair foils). A price Scryfall does have is never replaced. The list is downloaded at most about once a day and
 * cached; the lookup never blocks the caller.
 */
public final class CardKingdomPrices {
    private static final System.Logger LOG = System.getLogger(CardKingdomPrices.class.getName());
    private static final String URL = "https://api.cardkingdom.com/api/v2/pricelist";
    private static final Duration MAX_AGE = Duration.ofHours(20);
    private static CardKingdomPrices instance;

    /** {@code date} is when Card Kingdom published the list; prices are keyed by {@link #key}. */
    record PriceList(String date, Map<String, String> prices) {}

    private final Path cache;
    private final AtomicBoolean refreshing = new AtomicBoolean();
    private volatile PriceList list;

    CardKingdomPrices(Path cache) {
        this.cache = cache;
    }

    public static synchronized CardKingdomPrices shared() {
        if (instance == null)
            instance = new CardKingdomPrices(AppDataDirectory.cache().toPath().resolve("cardkingdom_prices.tsv"));
        return instance;
    }

    /** Loads the cached list, then downloads a newer one if it is old. Returns immediately. */
    public void refreshInBackground() {
        if (!refreshing.compareAndSet(false, true)) return;
        Thread worker = new Thread(() -> {
            try {
                if (list == null && Files.exists(cache)) list = load();
                if (list == null || Files.getLastModifiedTime(cache).toInstant()
                        .isBefore(Instant.now().minus(MAX_AGE))) download();
            } catch (Exception failure) {
                LOG.log(System.Logger.Level.WARNING, "Card Kingdom price refresh failed", failure);
            } finally {
                refreshing.set(false);
            }
        }, "card-kingdom-prices");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Gives the card a Card Kingdom price for each of its finishes that has none,
     * including zeroed Secret Lair foils. Does nothing until the list has loaded.
     */
    public Card fill(Card card) {
        PriceList current = list;
        if (current == null || card == null) return card;
        for (String finish : new String[]{"", "F", "E"}) {
            boolean zeroed = SecretLair.needsLookUp(card, finish);
            boolean missing = switch (finish) {
                case "F" -> !card.hasFoilPrice() && card.getFinishes().contains("foil");
                case "E" -> !card.hasEtchedPrice() && card.getFinishes().contains("etched");
                default -> !card.hasNormalPrice() && card.getFinishes().contains("nonfoil");
            };
            String price = current.prices().get(key(card.getProviderId(), finish));
            if (price == null || !zeroed && !missing) continue;
            switch (finish) {
                case "F" -> card.setFoilPrice(price);
                case "E" -> card.setEtchedPrice(price);
                default -> card.setPrice(price);
            }
            card.markCardKingdomPrice(finish.isEmpty() ? "N" : finish);
        }
        return card;
    }

    void use(PriceList prices) {
        list = prices;
    }

    /** Card Kingdom's near-mint retail price for this printing and finish, once the list has loaded. */
    public java.util.Optional<BigDecimal> retail(Card card, String finish) {
        PriceList current = list;
        if (current == null || card == null) return java.util.Optional.empty();
        String price = current.prices().get(key(card.getProviderId(), finish));
        if (price == null) return java.util.Optional.empty();
        try { return java.util.Optional.of(new BigDecimal(price)); } catch (NumberFormatException bad) { return java.util.Optional.empty(); }
    }

    /** One line of text for a price prompt. */
    public String suggestion(Card card, String finish) {
        PriceList current = list;
        if (current == null) return refreshing.get()
                ? "Card Kingdom prices are still downloading." : "Card Kingdom prices are unavailable.";
        String price = current.prices().get(key(card.getProviderId(), finish));
        if (price == null) return "Card Kingdom has no price for this printing.";
        return "Card Kingdom suggests $" + price + " (NM retail, " + current.date() + ")";
    }

    private static String key(String scryfallId, String finish) {
        String kind = "E".equalsIgnoreCase(finish) ? "E"
                : "F".equalsIgnoreCase(finish) || "S".equalsIgnoreCase(finish) ? "F" : "N";
        return scryfallId + "|" + kind;
    }

    /** Streams the download one product at a time; the full list is far too large to hold as JSON. */
    static PriceList parse(Reader reader) {
        JSONTokener json = new JSONTokener(reader);
        String date = "date unknown";
        Map<String, String> prices = new HashMap<>();
        if (json.nextClean() != '{') throw json.syntaxError("Expected an object");
        do {
            String field = json.nextValue().toString();
            if (json.nextClean() != ':') throw json.syntaxError("Expected ':'");
            if (!"data".equals(field)) {
                if (json.nextValue() instanceof JSONObject meta && "meta".equals(field))
                    date = meta.optString("created_at", date).split(" ")[0];
                continue;
            }
            if (json.nextClean() != '[') throw json.syntaxError("Expected a list");
            do {
                add(prices, (JSONObject) json.nextValue());
            } while (json.nextClean() == ',');
        } while (json.nextClean() == ',');
        if (prices.isEmpty()) throw new IllegalStateException("Card Kingdom list has no prices");
        return new PriceList(date, prices);
    }

    private static void add(Map<String, String> prices, JSONObject product) {
        String id = product.optString("scryfall_id", "");
        BigDecimal price;
        try { price = new BigDecimal(product.optString("price_retail", "0")); }
        catch (NumberFormatException bad) { return; } // one bad product must not lose the whole list
        if (id.isBlank() || price.signum() <= 0) return;
        String finish = !Boolean.parseBoolean(product.optString("is_foil")) ? ""
                : product.optString("variation").contains("Etched") ? "E" : "F";
        prices.putIfAbsent(key(id, finish), price.toPlainString());
    }

    private void download() throws IOException {
        HttpURLConnection connection = ProviderRequests.open(URL);
        try {
            if (connection.getResponseCode() != 200)
                throw new IOException("HTTP " + connection.getResponseCode());
            try (Reader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
                PriceList fresh = parse(reader);
                list = fresh;
                save(fresh);
            }
        } finally {
            connection.disconnect();
        }
    }

    void save(PriceList prices) throws IOException {
        StringBuilder text = new StringBuilder(prices.date()).append('\n');
        prices.prices().forEach((key, price) -> text.append(key).append('\t').append(price).append('\n'));
        AtomicFiles.write(cache, text.toString());
    }

    PriceList load() throws IOException {
        try (var lines = Files.newBufferedReader(cache, StandardCharsets.UTF_8)) {
            String date = lines.readLine();
            Map<String, String> prices = new HashMap<>();
            for (String line; (line = lines.readLine()) != null; ) {
                int tab = line.indexOf('\t');
                if (tab > 0) prices.put(line.substring(0, tab), line.substring(tab + 1));
            }
            return prices.isEmpty() ? null : new PriceList(date, prices);
        }
    }
}
