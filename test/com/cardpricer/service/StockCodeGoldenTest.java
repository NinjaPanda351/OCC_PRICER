package com.cardpricer.service;

import com.cardpricer.model.Card;
import com.cardpricer.model.CardEntry;
import com.cardpricer.model.Finish;
import com.cardpricer.model.TradeItem;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Golden table for POS stock codes. Rows were captured from the trade export path
 * (the behavior already in use at the store); every other exporter must agree.
 * Columns: Scryfall set, collector number, then codes for finish "", F, E, S.
 */
class StockCodeGoldenTest {
    private static final String[] FINISHES = {"", "F", "E", "S"};

    private static final String[][] GOLDEN = {
        // plain sets
        {"mkm", "1",       "MKM 1",   "MKM 1F",   "MKM 1E",   "MKM 1S"},
        {"pcy", "3",       "PCY 3",   "PCY 3F",   "PCY 3E",   "PCY 3S"},   // P-set that is not a promo set
        {"pip", "1",       "PIP 1",   "PIP 1F",   "PIP 1E",   "PIP 1S"},
        // set promos: collapse onto the base set's foil code, whatever the finish or suffix
        {"pm15", "12s",    "M15 12F", "M15 12F",  "M15 12F",  "M15 12F"},
        {"pm15", "12p",    "M15 12F", "M15 12F",  "M15 12F",  "M15 12F"},
        {"pm15", "12",     "M15 12F", "M15 12F",  "M15 12F",  "M15 12F"},
        {"pltr", "5★",     "LTR 5F",  "LTR 5F",   "LTR 5F",   "LTR 5F"},
        // The List resolves to the original printing
        {"plst", "MMQ-81", "MMQ 81",  "MMQ 81F",  "MMQ 81E",  "MMQ 81S"},
        // star printings drop the star; 40K surge and WAR Japanese art keep their own letters
        {"40k", "12★",     "40K 12",  "40K 12S",  "40K 12E",  "40K 12S"},
        {"war", "12★",     "WAR 12j", "WAR 12jF", "WAR 12jE", "WAR 12jS"},
        {"10e", "100★",    "XED 100", "XED 100F", "XED 100E", "XED 100S"},
    };

    private static Card card(String set, String number) {
        Card card = new Card("Example", set, number);
        card.setPrice("1.00");
        card.setFoilPrice("2.00");
        card.setEtchedPrice("3.00");
        return card;
    }

    private static String codeFor(Card card, String finish) {
        return StockCodePolicy.code(card, Finish.fromCode(finish));
    }

    @Test
    void goldenTable() {
        for (String[] row : GOLDEN)
            for (int i = 0; i < FINISHES.length; i++)
                assertEquals(row[2 + i], codeFor(card(row[0], row[1]), FINISHES[i]),
                        row[0] + " " + row[1] + " finish '" + FINISHES[i] + "'");
    }

    /** The trade exporter and the price-list/inventory exporters must agree on every row of the table. */
    @Test
    void tradeAndCatalogExportersAgree() {
        for (String[] row : GOLDEN)
            for (int i = 0; i < FINISHES.length; i++) {
                Card card = card(row[0], row[1]);
                String finish = FINISHES[i];
                String trade = StockCodePolicy.of(new TradeItem(card, !finish.isEmpty(), 1, finish)).code();
                String entry = new CardEntry(card, Finish.fromCode(finish)).getSetCollectorCode();
                assertEquals(trade, entry, row[0] + " " + row[1] + " finish '" + finish + "'");
            }
    }

    @Test
    void surgePrintingsNeedAProviderSurgeTypeOr40kNumbering() {
        Card plain = card("pip", "882");
        assertEquals(false, plain.hasSurgeFoil());
        plain.setPromoTypes(List.of("surgefoil"));
        assertEquals(true, plain.hasSurgeFoil());
        assertEquals("PIP 882S", StockCodePolicy.code(plain, StockCodePolicy.foilFinish(plain)));
        assertEquals(true, card("40k", "129★").hasSurgeFoil());
        assertEquals(false, card("40k", "129").hasSurgeFoil());
        assertEquals(Finish.FOIL, StockCodePolicy.foilFinish(card("mkm", "1")));
    }

    @Test
    void priceListKeepsOneRowPerCodeAndSurgeReplacesPlainFoil() {
        Card surge = card("pip", "882");
        surge.setPromoTypes(List.of("surgefoil"));
        surge.setPrice(null);
        var codes = CsvExportService.flattenCards(List.of(surge)).stream().map(CardEntry::getSetCollectorCode).toList();
        assertEquals(List.of("PIP 882S", "PIP 882E"), codes);

        // Three promo printings and the base foil all claim "M15 12F": the base printing keeps it.
        Card promoA = card("pm15", "12"), promoB = card("pm15", "12s"), base = card("m15", "12");
        var all = CsvExportService.flattenCards(List.of(promoA, promoB, base)).stream()
                .map(CardEntry::getSetCollectorCode).toList();
        assertEquals(all.size(), new java.util.HashSet<>(all).size());
        assertEquals(1, all.stream().filter("M15 12F"::equals).count());
    }
}
