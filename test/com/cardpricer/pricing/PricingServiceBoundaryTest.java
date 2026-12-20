package com.cardpricer.pricing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class PricingServiceBoundaryTest {
    private final PricingService pricing = new PricingService();

    private static BigDecimal d(String value) { return new BigDecimal(value); }
    private static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, d(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    @ParameterizedTest
    @CsvSource({
            "0.74, 0.50", "0.75, 1.00",
            "1.24, 1.00", "1.25, 1.50",
            "9.24, 9.00", "9.25, 10.00",  // 9.50 is promoted to 10
            "9.49, 10.00", "9.50, 10.00", "9.74, 10.00", "9.75, 10.00", "9.999, 10.00",
            "10.00, 10.00", "10.49, 10.00", "10.50, 11.00", "99.50, 100.00", "1234.49, 1234.00",
    })
    void roundingStepsToHalfDollarsBelowTenAndWholeDollarsFromTen(String raw, String expected) {
        assertMoney(expected, pricing.applyPricingRules(d(raw), "common"));
    }

    @ParameterizedTest
    @CsvSource({"common, 0.10", "uncommon, 0.25", "rare, 0.50", "mythic, 0.50", "UNCOMMON, 0.25", "Rare, 0.50",
            "Mythic, 0.50", "special, 0.10", "bonus, 0.10", "'', 0.10"})
    void eachRarityHasItsMinimum(String rarity, String minimum) {
        assertMoney(minimum, pricing.getMinimumByRarity(rarity));
    }

    @Test void aMissingRarityUsesTheCommonMinimum() {
        assertMoney("0.10", pricing.getMinimumByRarity(null));
    }

    @ParameterizedTest
    @CsvSource({
            "0.01, common, 0.10", "0.24, common, 0.10", "0.25, common, 0.50",
            "0.01, rare, 0.50", "0.49, rare, 0.50", "0.01, mythic, 0.50",
    })
    void cheapCardsAreRaisedToTheirFloorOrRounded(String raw, String rarity, String expected) {
        assertMoney(expected, pricing.applyPricingRules(d(raw), rarity));
    }

    /**
     * Current behavior, reported as suspicious: the documented uncommon minimum is $0.25, but the floor is applied
     * before half-dollar rounding, so 0.25 rounds up and an uncommon never prices at $0.25.
     */
    @ParameterizedTest
    @CsvSource({"0.01", "0.24", "0.25", "0.26", "0.74"})
    void anUncommonBelowSeventyFiveCentsPricesAtFiftyCents(String raw) {
        assertMoney("0.50", pricing.applyPricingRules(d(raw), "uncommon"));
    }

    @Test void zeroStaysZeroSoAnUnpricedCardIsNotHiddenByAFloor() {
        assertMoney("0", pricing.applyPricingRules(d("0"), "mythic"));
        assertMoney("0", pricing.applyPricingRules(d("0.00"), "common"));
    }

    @Test void invalidPrices() {
        assertThrows(NullPointerException.class, () -> pricing.applyPricingRules(null, "rare"));
        // Current behavior, reported: a negative raw price is not rejected, it becomes the floor.
        assertMoney("0.50", pricing.applyPricingRules(d("-5"), "rare"));
        assertThrows(IllegalArgumentException.class, () -> pricing.applyConditionMultiplier(null, "LP"));
        assertThrows(IllegalArgumentException.class, () -> pricing.applyConditionMultiplier(d("-0.01"), "LP"));
        assertThrows(IllegalArgumentException.class, () -> pricing.applyConditionMultiplier(d("-0.01"), "NM"));
    }

    @ParameterizedTest
    @CsvSource({
            "100.00, LP, 80", "100.00, MP, 64", "100.00, HP, 51", "100.00, DMG, 41",
            "20.00, LP, 16", "20.00, MP, 13", "20.00, HP, 10", "20.00, DMG, 8.00",
            "13.00, LP, 10", "12.00, LP, 10",  // 9.60 rounds to 9.50 and is promoted to 10
            "11.00, LP, 9.00", "4.00, MP, 2.50",
            "1.00, LP, 1.00",                  // half-dollar rounding can erase the discount
            "0.50, LP, 0.50", "0.50, MP, 0.50", "0.50, HP, 0.50",
            "0.10, DMG, 0.10", "0.05, DMG, 0.05", "0.00, DMG, 0",
    })
    void conditionMultipliersRoundAndNeverExceedTheBase(String base, String condition, String expected) {
        assertMoney(expected, pricing.applyConditionMultiplier(d(base), condition));
    }

    /** Rarity minimums do not apply to worn cards. */
    @Test void aDamagedFiftyCentCardDropsToTenCents() {
        assertMoney("0.10", pricing.applyConditionMultiplier(d("0.50"), "DMG"));
    }

    @Test void nearMintReturnsTheBaseUntouched() {
        var base = d("9.37");
        assertSame(base, pricing.applyConditionMultiplier(base, "NM"));
    }

    @Test void unrecognisedConditionsAreTreatedAsNearMint() {
        for (String condition : new String[]{"XX", "lp", ""}) {
            assertEquals(0, pricing.getConditionIndex(condition), condition);
            assertMoney("4.00", pricing.applyConditionMultiplier(d("4.00"), condition));
        }
        assertEquals(0, pricing.getConditionIndex(null));
        assertMoney("4.00", pricing.applyConditionMultiplier(d("4.00"), null));
    }

    @Test void conditionIndexesFollowBestToWorst() {
        String[] order = {"NM", "LP", "MP", "HP", "DMG"};
        for (int i = 0; i < order.length; i++) assertEquals(i, pricing.getConditionIndex(order[i]));
    }
}
