package com.cardpricer.service;

import com.cardpricer.model.Card;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import static com.cardpricer.service.ConditionPricing.Basis.*;
import static org.junit.jupiter.api.Assertions.*;

class ConditionPricingTest {
    private static BigDecimal d(String text) { return new BigDecimal(text); }
    private static Card bolt() {
        var card = new Card("Lightning Bolt", "M10", "146");
        card.setRarity("common");card.setPrice("4.00");card.setTcgplayerIds("32656", "");
        return card;
    }
    private static TcgConditionPrices tcg(TcgConditionPrices.Sku... skus) {
        var prices = new TcgConditionPrices(java.nio.file.Path.of("unused"), url -> { throw new AssertionError("No network in tests: " + url); });
        prices.useSetIds(Map.of("M10", 68));prices.use(68, Map.of(32656L, List.of(skus)));
        return prices;
    }
    private static TcgConditionPrices.Sku sku(String condition, String variant, String market, int listings) {
        return new TcgConditionPrices.Sku(condition, variant, market == null ? null : d(market), null, null, listings);
    }
    private static ConditionPricing pricing(TcgConditionPrices prices, boolean enabled) { return new ConditionPricing(new PricingService(), prices, () -> enabled); }

    @Test void nearMintIsTheMarketPriceAndWornConditionsUseTcgplayerWhenListingsAreEnough() {
        var prices = tcg(sku("LP", "Normal", "2.50", 25), sku("MP", "Normal", "2.00", 10));
        var pricing = pricing(prices, true);
        assertEquals(NEAR_MINT, pricing.quote(bolt(), "", "NM", d("4.00")).basis());
        var lp = pricing.quote(bolt(), "", "LP", d("4.00"));
        assertEquals(TCGPLAYER, lp.basis());assertEquals(0, d("2.50").compareTo(lp.value()));
        assertFalse(lp.flagged());assertTrue(lp.note().contains("25 listings"));
        assertEquals(0, d("2.00").compareTo(pricing.quote(bolt(), "", "MP", d("4.00")).value()));
    }

    @Test void aWorseConditionNeverPricesAboveABetterOne() {
        var prices = tcg(sku("LP", "Normal", "2.00", 20), sku("MP", "Normal", "3.00", 20));
        var mp = pricing(prices, true).quote(bolt(), "", "MP", d("4.00"));
        assertEquals(0, d("2.00").compareTo(mp.value()), "MP is held to LP");
        assertTrue(mp.note().contains("held"));
        var nearMint = tcg(sku("LP", "Normal", "9.00", 20));
        assertEquals(0, d("4.00").compareTo(pricing(nearMint, true).quote(bolt(), "", "LP", d("4.00")).value()), "and LP to NM");
    }

    @Test void thinMissingOrUnknownDataFallsBackToPercentagesAndIsFlagged() {
        var thin = pricing(tcg(sku("LP", "Normal", "1.00", 2)), true).quote(bolt(), "", "LP", d("4.00"));
        assertEquals(FALLBACK, thin.basis());assertTrue(thin.flagged());assertTrue(thin.note().contains("only 2 listings"));
        assertEquals(0, new PricingService().applyConditionMultiplier(d("4.00"), "LP").compareTo(thin.value()), "same number as the percentage");
        var missing = pricing(tcg(), true).quote(bolt(), "", "HP", d("4.00"));
        assertTrue(missing.flagged());assertTrue(missing.note().contains("no HP price"));
        var noId = bolt();noId.setTcgplayerIds("", "");
        var unknown = pricing(tcg(), true).quote(noId, "", "LP", d("4.00"));
        assertTrue(unknown.flagged());assertTrue(unknown.note().contains("no product matching"));
        var noListings = pricing(tcg(sku("LP", "Normal", null, 0)), true).quote(bolt(), "", "LP", d("4.00"));
        assertTrue(noListings.flagged());
    }

    @Test void foilUsesTheFoilSkuAndTheSettingTurnsItOff() {
        var prices = tcg(sku("LP", "Normal", "2.00", 20), sku("LP", "Foil", "8.00", 20));
        var foil = bolt();foil.setFoilPrice("12.00");
        assertEquals(0, d("8.00").compareTo(pricing(prices, true).quote(foil, "F", "LP", d("12.00")).value()));
        var off = pricing(prices, false).quote(bolt(), "", "LP", d("4.00"));
        assertEquals(PERCENTAGE, off.basis());assertFalse(off.flagged());
        assertEquals(0, new PricingService().applyConditionMultiplier(d("4.00"), "LP").compareTo(off.value()));
    }

    @Test void aCardWithoutASavedIdIsMatchedThroughItsScryfallId() {
        var prices = new TcgConditionPrices(java.nio.file.Path.of("unused"), url -> { throw new AssertionError(url); });
        prices.useSetIds(Map.of("USG", 118));
        var cradle = new Card("Gaea's Cradle", "USG", "321");cradle.setRarity("rare");cradle.setProviderId("25b0b816");
        prices.use(118, Map.of(6883L, List.of(sku("LP", "Normal", "1409.53", 25), sku("DMG", "Normal", "1048.78", 6))),
                TcgConditionPrices.parseProductIds("{\"products\":[{\"id\":6883,\"name\":\"Gaea's Cradle\",\"scryfall_id\":\"25b0b816\"},"
                        + "{\"id\":1,\"name\":\"No id\"},{\"id\":9,\"name\":\"Mana Vault (Foil Etched)\",\"scryfall_id\":\"vault\"}]}"));
        var dmg = pricing(prices, true).quote(cradle, "", "DMG", d("1696.21"));
        assertEquals(TCGPLAYER, dmg.basis());assertEquals(0, d("1049").compareTo(dmg.value()));
        assertEquals(9L, TcgConditionPrices.parseProductIds("{\"products\":[{\"id\":9,\"name\":\"Mana Vault (Foil Etched)\",\"scryfall_id\":\"vault\"}]}").get("vault")[1]);
    }

    @Test void aPriceWithoutAListingCountIsStillUsedAndSaysSo() {
        var prices = tcg(new TcgConditionPrices.Sku("LP", "Foil", d("207.66"), d("166.99"), null, TcgConditionPrices.UNKNOWN));
        var foil = bolt();foil.setFoilPrice("208.03");
        var lp = pricing(prices, true).quote(foil, "F", "LP", d("208.03"));
        assertEquals(TCGPLAYER, lp.basis());assertTrue(lp.note().contains("count not reported"));
        assertEquals(TcgConditionPrices.UNKNOWN, TcgConditionPrices.parseSkus("{\"products\":{\"1\":{\"9\":{\"cnd\":\"LP\",\"var\":\"Foil\",\"lng\":\"EN\",\"mkt\":2}}}}").get(1L).getFirst().listings());
    }

    @Test void parsesTcgTrackingFilesKeepingEnglishSkusOnly() {
        var json = "{\"products\":{\"32656\":{\"1\":{\"cnd\":\"LP\",\"var\":\"Normal\",\"lng\":\"EN\",\"mkt\":0.9,\"low\":0.7,\"hi\":1.67,\"cnt\":25,\"mp\":0.87},"
                + "\"2\":{\"cnd\":\"LP\",\"var\":\"Normal\",\"lng\":\"FR\",\"mkt\":5,\"cnt\":9},\"3\":{\"cnd\":\"DMG\",\"var\":\"Foil\",\"lng\":\"EN\",\"mp\":0}}}}";
        var skus = TcgConditionPrices.parseSkus(json).get(32656L);
        assertEquals(2, skus.size());
        assertEquals(25, skus.stream().filter(s -> s.condition().equals("LP")).findFirst().orElseThrow().listings());
        assertNull(skus.stream().filter(s -> s.condition().equals("DMG")).findFirst().orElseThrow().market());
        assertEquals(68, TcgConditionPrices.parseSetIds("{\"sets\":[{\"id\":68,\"abbreviation\":\"m10\"}]}").get("M10"));
    }
}
