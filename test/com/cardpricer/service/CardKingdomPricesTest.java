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
    void skipsAProductWithAMalformedPrice() {
        var list = CardKingdomPrices.parse(new StringReader("""
                {"data":[
                 {"scryfall_id":"a","is_foil":"false","variation":"","price_retail":"n/a"},
                 {"scryfall_id":"b","is_foil":"false","variation":"","price_retail":null},
                 {"scryfall_id":"c","is_foil":"false","variation":"","price_retail":"2.50"}]}"""));
        assertEquals(java.util.Map.of("c|N", "2.50"), list.prices());
    }

    @Test
    void fillsOnlyMissingAndSecretLairPrices() {
        var prices = new CardKingdomPrices(directory.resolve("ck.tsv"));
        prices.use(new CardKingdomPrices.PriceList("2026-12-12", java.util.Map.of("a|N", "24.99", "a|F", "29.99")));
        Card lair = new Card("Super State", "SLD", "2081");
        lair.setProviderId("a");
        lair.setFinishes(java.util.List.of("nonfoil", "foil"));
        lair.setPrice("22.90");
        lair.setFoilPrice("0.00");
        prices.fill(lair);
        assertEquals("29.99", lair.getFoilPrice());
        assertEquals("22.90", lair.getPrice());
        assertTrue(lair.copy().isCardKingdomPrice("F"));
        assertFalse(lair.isCardKingdomPrice(""));
    }

    @Test
    void saysWhenPricesAreUnavailable() {
        var prices = new CardKingdomPrices(directory.resolve("missing.tsv"));
        assertEquals("Card Kingdom prices are unavailable.",
                prices.suggestion(new Card("Promo", "PEOE", "1"), "F"));
    }
}
