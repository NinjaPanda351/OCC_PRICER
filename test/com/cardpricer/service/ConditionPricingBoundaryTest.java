package com.cardpricer.service;

import com.cardpricer.model.Card;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static com.cardpricer.service.ConditionPricing.Basis.*;
import static org.junit.jupiter.api.Assertions.*;

class ConditionPricingBoundaryTest {
    private static BigDecimal d(String text) { return new BigDecimal(text); }
    private static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, d(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    private static Card card(String rarity) {
        var card = new Card("Synthetic", "TST", "1");
        card.setRarity(rarity);
        card.setTcgplayerIds("1", "2");
        return card;
    }
    private static TcgConditionPrices.Sku sku(String condition, String variant, String market, int listings) {
        return new TcgConditionPrices.Sku(condition, variant, d(market), null, null, listings);
    }
    private static TcgConditionPrices prices(Map<Long, List<TcgConditionPrices.Sku>> products) {
        var prices = new TcgConditionPrices(Path.of("unused"), url -> { throw new AssertionError("No network: " + url); });
        prices.useSetIds(Map.of("TST", 1));
        prices.use(1, products);
        return prices;
    }
    private static ConditionPricing enabled(TcgConditionPrices.Sku... skus) {
        return new ConditionPricing(new PricingService(), prices(Map.of(1L, List.of(skus))), () -> true);
    }

    @ParameterizedTest
    @CsvSource({"NM", "nm", "XX", "''"})
    void nearMintAndUnknownConditionsUseTheRoundedMarketPrice(String condition) {
        var quote = enabled().quote(card("rare"), "", condition, d("9.50"));
        assertEquals(NEAR_MINT, quote.basis());
        assertMoney("10", quote.value());
        assertEquals("", quote.note());
        assertFalse(quote.flagged());
    }

    @Test void aNullConditionIsNearMintAndALowercaseOneIsRecognised() {
        assertEquals(NEAR_MINT, enabled().quote(card("rare"), "", null, d("4")).basis());
        var quote = enabled(sku("LP", "Normal", "2.00", 5)).quote(card("rare"), "", "lp", d("4"));
        assertEquals(TCGPLAYER, quote.basis());
        assertMoney("2.00", quote.value());
    }

    @ParameterizedTest
    @CsvSource({"LP, 8", "MP, 6.50", "HP, 5.00", "DMG, 4.00"})
    void withTheSettingOffEachConditionUsesItsPercentage(String condition, String expected) {
        var pricing = new ConditionPricing(new PricingService(), prices(Map.of()), () -> false);
        var quote = pricing.quote(card("rare"), "", condition, d("10"));
        assertEquals(PERCENTAGE, quote.basis());
        assertFalse(quote.flagged());
        assertMoney(expected, quote.value());
    }

    @Test void threeListingsAreEnoughAndTwoAreNot() {
        var enough = enabled(sku("LP", "Normal", "1.00", ConditionPricing.MIN_LISTINGS)).quote(card("rare"), "", "LP", d("4"));
        assertEquals(TCGPLAYER, enough.basis());
        assertMoney("1.00", enough.value());
        var thin = enabled(sku("LP", "Normal", "1.00", 2)).quote(card("rare"), "", "LP", d("4"));
        assertEquals(FALLBACK, thin.basis());
        assertMoney("3.00", thin.value());
    }

    @Test void oneOrNoListingsAreWordedCorrectly() {
        var one = enabled(sku("LP", "Normal", "1.00", 1)).quote(card("rare"), "", "LP", d("4"));
        assertEquals("Used the condition percentage: TCGplayer LP has only 1 listing.", one.note());
        var none = enabled(sku("LP", "Normal", "1.00", 0)).quote(card("rare"), "", "LP", d("4"));
        assertEquals("Used the condition percentage: TCGplayer LP has only 0 listings.", none.note());
    }

    @Test void aWornTcgplayerPriceKeepsOnlyTheTenCentFloor() {
        for (String rarity : new String[] {"common", "uncommon", "rare", "mythic"}) {
            var quote = enabled(sku("LP", "Normal", "0.02", 5)).quote(card(rarity), "", "LP", d("4"));
            assertEquals(TCGPLAYER, quote.basis());
            assertMoney("0.10", quote.value());
        }
    }

    /** Rarity minimums do not apply to worn cards. */
    @Test void theFallbackDoesNotReapplyTheRarityFloor() {
        var quote = enabled().quote(card("rare"), "", "DMG", d("0.50"));
        assertEquals(FALLBACK, quote.basis());
        assertMoney("0.10", quote.value());
    }

    @Test void aPriceEqualToTheCeilingIsNotReportedAsHeld() {
        var equal = enabled(sku("LP", "Normal", "4.00", 5)).quote(card("rare"), "", "LP", d("4"));
        assertMoney("4.00", equal.value());
        assertFalse(equal.note().contains("held"), equal.note());
    }

    @Test void aFallbackIsHeldToABetterRealPrice() {
        var quote = enabled(sku("LP", "Normal", "1.00", 5)).quote(card("rare"), "", "HP", d("4"));
        assertEquals(FALLBACK, quote.basis());
        assertMoney("1.00", quote.value());
        assertTrue(quote.note().contains("no HP price"), quote.note());
    }

    /**
     * Current behavior, reported: an estimated LP does not cap a real MP price, so MP can quote above LP although
     * the class says a worn condition is never above a better one.
     */
    @Test void aRealPriceCanExceedAnEstimatedBetterCondition() {
        var pricing = enabled(sku("LP", "Normal", "1.00", 1), sku("MP", "Normal", "3.50", 5));
        assertMoney("3.00", pricing.quote(card("rare"), "", "LP", d("4")).value());
        assertMoney("3.50", pricing.quote(card("rare"), "", "MP", d("4")).value());
    }

    @Test void anUnpricedCardStaysAtZeroEvenWithARealWornPrice() {
        var quote = enabled(sku("LP", "Normal", "2.00", 5)).quote(card("rare"), "", "LP", d("0"));
        assertMoney("0", quote.value());
        assertTrue(quote.note().contains("held"), quote.note());
    }

    @ParameterizedTest
    @CsvSource({"F, 1", "S, 1", "f, 1", "E, 2"})
    void foilSurgeAndEtchedUseTheFoilSkuOfTheirProduct(String finish, long product) {
        var products = Map.of(product, List.of(sku("LP", "Foil", "7.00", 5)));
        var pricing = new ConditionPricing(new PricingService(), prices(products), () -> true);
        var quote = pricing.quote(card("rare"), finish, "LP", d("12"));
        assertEquals(TCGPLAYER, quote.basis());
        assertMoney("7", quote.value());
    }

    @Test void aSetTcgplayerDoesNotHaveFallsBackWithTheReason() {
        var card = card("rare");
        card.setSetCode("zzz");
        var quote = enabled().quote(card, "", "LP", d("4"));
        assertTrue(quote.flagged());
        assertEquals("Used the condition percentage: TCGplayer has no set matching ZZZ.", quote.note());
    }

    @Test void aNullPriceIsRejected() {
        var pricing = enabled();
        var card = card("rare");
        assertThrows(NullPointerException.class, () -> pricing.quote(card, "", "LP", null));
    }

    @Test void theSettingDefaultsOnAndIsRemembered() {
        boolean before = ConditionPricing.enabledInSettings();
        try {
            ConditionPricing.setEnabledInSettings(false);
            assertFalse(ConditionPricing.enabledInSettings());
            var quote = ConditionPricing.standard(new PricingService()).quote(card("rare"), "", "LP", d("10"));
            assertEquals(PERCENTAGE, quote.basis());
            ConditionPricing.setEnabledInSettings(true);
            assertTrue(ConditionPricing.enabledInSettings());
        } finally {
            ConditionPricing.setEnabledInSettings(before);
        }
    }
}
