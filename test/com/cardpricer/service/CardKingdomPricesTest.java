package com.cardpricer.service;

import com.cardpricer.model.Card;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.StringReader;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CardKingdomPricesTest {
    @TempDir Path directory;

    @Test
    void parsesEachFinishAndSurvivesTheCache() throws Exception {
        var list = CardKingdomPrices.parse(new StringReader("""
                {"meta":{"created_at":"2026-12-12 23:10:41"},"data":[
                 {"scryfall_id":"a","is_foil":"false","variation":"","price_retail":"1.00"},
                 {"scryfall_id":"a","is_foil":"true","variation":"1 - Foil","price_retail":"2.00"},
                 {"scryfall_id":"a","is_foil":"true","variation":"1 - Foil Etched","price_retail":"3.00"},
                 {"scryfall_id":"b","is_foil":"false","variation":"","price_retail":"0.00"}]}"""));
        assertEquals("2026-12-12", list.date());
        assertEquals(3, list.prices().size());

        var prices = new CardKingdomPrices(directory.resolve("ck.tsv"));
        prices.save(list);
        assertEquals(list, prices.load());
    }

    @Test
    void saysWhenPricesAreUnavailable() {
        var prices = new CardKingdomPrices(directory.resolve("missing.tsv"));
        assertEquals("Card Kingdom prices are unavailable.",
                prices.suggestion(new Card("Promo", "PEOE", "1"), "F"));
    }
}
