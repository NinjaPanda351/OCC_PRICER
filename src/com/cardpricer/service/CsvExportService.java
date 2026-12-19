package com.cardpricer.service;

import com.cardpricer.model.Card;
import com.cardpricer.model.CardEntry;
import com.cardpricer.model.Finish;
import com.cardpricer.model.OrderItem;
import com.cardpricer.util.AppDataDirectory;
import java.io.IOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Writes catalog exports and invoices to UTF-8 CSV files. */
public class CsvExportService {
    private final Path dataDirectory;
    private final Path pricesDirectory;

    public enum ExportFormat {
        IMPORT_UTILITY, ITEM_WIZARD, ITEM_WIZARD_CHANGE_QTY_ZERO
    }

    public CsvExportService() {
        this(AppDataDirectory.root().toPath());
    }

    /** Explicit storage location, also allowing tests to avoid user data. */
    public CsvExportService(Path dataDirectory) {
        this.dataDirectory = dataDirectory;
        this.pricesDirectory = dataDirectory.resolve("prices");
    }

    public void exportCardsToCsv(List<Card> cards, String filename, ExportFormat format) throws IOException {
        Files.createDirectories(pricesDirectory);
        try (Writer writer = Files.newBufferedWriter(pricesDirectory.resolve(filename), StandardCharsets.UTF_8)) {
            CardCsvEncoder.write(writer, flattenCards(cards), format);
        }
    }

    public void exportCardsToCsv(List<Card> cards, String filename) throws IOException {
        exportCardsToCsv(cards, filename, ExportFormat.IMPORT_UTILITY);
    }

    public static List<CardEntry> flattenCards(List<Card> cards) {
        List<CardEntry> entries = new ArrayList<>();
        Set<CardEntry> starEntries = new HashSet<>();
        Set<CardEntry> aliasEntries = new HashSet<>();
        for (Card card : cards) {
            int first = entries.size();
            if (card.hasNormalPrice()) entries.add(new CardEntry(card, Finish.NORMAL));
            // A surge printing's foil price is its surge price; it has no separate plain-foil stock.
            if (card.hasFoilPrice()) entries.add(new CardEntry(card, StockCodePolicy.foilFinish(card)));
            if (card.hasEtchedPrice()) entries.add(new CardEntry(
                    StockCodePolicy.code(card, Finish.ETCHED),
                    card.getName(),card.getEtchedPriceAsBigDecimal(),card.getRarity(),card.getArtist()));
            var added = entries.subList(first, entries.size());
            if (card.getCollectorNumber().contains("★")) starEntries.addAll(added);
            if (StockCodePolicy.of(card, Finish.NORMAL).promoAlias()) aliasEntries.addAll(added);
        }
        // A star printing that shares a plain printing's code must not overwrite that price.
        Set<String> plainCodes = entries.stream().filter(entry -> !starEntries.contains(entry))
                .map(CardEntry::getSetCollectorCode).collect(Collectors.toSet());
        entries.removeIf(entry -> starEntries.contains(entry) && plainCodes.contains(entry.getSetCollectorCode()));
        return onePerCode(entries, aliasEntries);
    }

    /**
     * Promo printings alias onto their base set's foil code, so several printings can claim one code.
     * Keep one row per code: a printing that owns the code outright beats a promo alias, otherwise the first wins.
     */
    private static List<CardEntry> onePerCode(List<CardEntry> entries, Set<CardEntry> aliases) {
        Map<String, Integer> position = new HashMap<>();
        List<CardEntry> kept = new ArrayList<>();
        for (CardEntry entry : entries) {
            Integer at = position.putIfAbsent(entry.getSetCollectorCode(), kept.size());
            if (at == null) kept.add(entry);
            else if (aliases.contains(kept.get(at)) && !aliases.contains(entry)) kept.set(at, entry);
        }
        return kept;
    }

    public void exportInvoiceToCsv(List<OrderItem> items, String filename) throws IOException {
        Files.createDirectories(dataDirectory);
        try (Writer writer = Files.newBufferedWriter(dataDirectory.resolve(filename), StandardCharsets.UTF_8)) {
            writeInvoice(writer, items);
        }
    }

    public static void writeInvoice(Writer writer, List<OrderItem> items) throws IOException {
        CsvRows.write(writer, "Set Collector Code", "Card Name", "Finish", "Quantity", "Unit Price", "Total Price");
        BigDecimal grandTotal = BigDecimal.ZERO;
        int totalQuantity = 0;
        for (OrderItem item : items) {
            Card card = item.getCard();
            String code = StockCodePolicy.code(card, item.isFoil() ? StockCodePolicy.foilFinish(card) : Finish.NORMAL);
            CsvRows.write(writer, code, card.getName(), item.getFinish(), item.getQuantity(),
                    CsvRows.money(item.getUnitPrice()), CsvRows.money(item.getTotalPrice()));
            grandTotal = grandTotal.add(item.getTotalPrice());
            totalQuantity += item.getQuantity();
        }
        CsvRows.write(writer, "TOTAL", "", "", totalQuantity, "", CsvRows.money(grandTotal));
    }
}
