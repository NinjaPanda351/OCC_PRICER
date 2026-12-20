package com.cardpricer.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SettlementEngineBoundaryTest {
    private final SettlementEngine engine = new SettlementEngine();

    private static BigDecimal d(String value) { return new BigDecimal(value); }
    private static BigDecimal cents(long value) { return BigDecimal.valueOf(value, 2); }
    private static SettlementEngine.Line line(String id, String market, String credit, String check) {
        return new SettlementEngine.Line(id, 1, d(market), d(credit), d(check), true);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void nonPositiveQuantitiesAreRejected(int quantity) {
        assertThrows(IllegalArgumentException.class,
                () -> new SettlementEngine.Line("a", quantity, d("1"), d("1"), d("1"), true));
    }

    @Test void nullMissingNegativeAndSubCentAmountsAreRejected() {
        var one = BigDecimal.ONE;
        assertThrows(NullPointerException.class, () -> new SettlementEngine.Line(null, 1, one, one, one, true));
        assertThrows(IllegalArgumentException.class, () -> new SettlementEngine.Line("a", 1, null, one, one, true));
        assertThrows(IllegalArgumentException.class, () -> new SettlementEngine.Line("a", 1, one, null, one, true));
        assertThrows(IllegalArgumentException.class, () -> new SettlementEngine.Line("a", 1, one, one, null, true));
        assertThrows(IllegalArgumentException.class, () -> line("a", "-0.01", "0", "0"));
        assertThrows(IllegalArgumentException.class, () -> line("a", "1.005", "0", "0"));
    }

    @Test void payoutMayEqualButNotExceedMarketByACent() {
        assertEquals(d("1.00"), line("a", "1", "1.00", "1.00").credit());
        assertThrows(IllegalArgumentException.class, () -> line("a", "1.00", "1.01", "0"));
        assertThrows(IllegalArgumentException.class, () -> line("a", "1.00", "0", "1.01"));
    }

    @Test void trailingZerosAreNormalisedToCents() {
        var normalised = line("a", "1.5000", "1", "0.500");
        assertEquals(d("1.50"), normalised.market());
        assertEquals(d("1.00"), normalised.credit());
        assertEquals(d("0.50"), normalised.check());
    }

    @Test void inventoryPaysNothingAndIgnoresTheTypedSplit() {
        var result = engine.settle(List.of(line("a", "10", "5", "4")), "inventory", d("99"), d("-1"));
        assertEquals(d("0.00"), result.total());
        assertEquals(d("0.00"), result.stockCost());
        assertEquals(d("10.00"), result.market());
    }

    @Test void singleTenderModesIgnoreTheTypedSplit() {
        var lines = List.of(line("a", "10", "5", "4"));
        var credit = engine.settle(lines, "credit", d("999"), d("999"));
        assertEquals(d("5.00"), credit.credit());
        assertEquals(d("0.00"), credit.check());
        var check = engine.settle(lines, "check", d("999"), d("999"));
        assertEquals(d("0.00"), check.credit());
        assertEquals(d("4.00"), check.check());
    }

    @Test void anEmptyTradeSettlesToZero() {
        for (String payment : List.of("credit", "check", "inventory", "partial")) {
            var result = engine.settle(List.of(), payment, d("0"), d("0"));
            assertEquals(d("0.00"), result.total(), payment);
            assertTrue(result.lines().isEmpty(), payment);
        }
    }

    @Test void unknownPaymentModesAreRejected() {
        List<SettlementEngine.Line> lines = List.of();
        assertThrows(IllegalArgumentException.class, () -> engine.settle(lines, "Credit", null, null));
        assertThrows(IllegalArgumentException.class, () -> engine.settle(lines, "", null, null));
        assertThrows(NullPointerException.class, () -> engine.settle(lines, null, null, null));
    }

    @Test void aSplitNeedsBothAmounts() {
        var lines = List.of(line("a", "10", "5", "4"));
        assertThrows(IllegalArgumentException.class, () -> engine.settle(lines, "partial", null, d("4")));
        assertThrows(IllegalArgumentException.class, () -> engine.settle(lines, "partial", d("5"), null));
    }

    @Test void eitherTenderOverItsQuoteIsRejected() {
        var lines = List.of(line("a", "10", "5", "4"));
        assertThrows(IllegalArgumentException.class, () -> engine.settle(lines, "partial", d("5.01"), d("0")));
        assertThrows(IllegalArgumentException.class, () -> engine.settle(lines, "partial", d("0"), d("4.01")));
    }

    @ParameterizedTest
    @CsvSource({
            "50.00, 40.00, 0.01, 39.99",
            "50.00, 40.00, 49.99, 0.01",
            "2.00, 1.00, 0.01, 1.00",   // 0.995 rounds half up
            "2.00, 1.00, 1.99, 0.01",   // 0.005 rounds half up
            "3.00, 1.00, 1.00, 0.67",
            "100.00, 0.01, 60.00, 0.00",
    })
    void theOnlyAcceptedCheckIsTheCentRoundedComplement(String allCredit, String allCheck, String credit, String check) {
        var lines = List.of(line("a", "200", allCredit, allCheck));
        assertEquals(d(check), SettlementEngine.remainingCheck(d(allCredit), d(allCheck), d(credit)));
        assertEquals(d(check), engine.settle(lines, "partial", d(credit), d(check)).check());
        var oneCentOver = d(check).add(d("0.01"));
        assertThrows(IllegalArgumentException.class, () -> engine.settle(lines, "partial", d(credit), oneCentOver));
        if (d(check).signum() > 0) {
            var oneCentUnder = d(check).subtract(d("0.01"));
            assertThrows(IllegalArgumentException.class, () -> engine.settle(lines, "partial", d(credit), oneCentUnder));
        }
    }

    @Test void theMismatchMessageNamesTheExpectedCheck() {
        var lines = List.of(line("a", "100", "50", "40"));
        var failure = assertThrows(IllegalArgumentException.class,
                () -> engine.settle(lines, "partial", d("25"), d("19")));
        assertTrue(failure.getMessage().contains("$20.00"), failure.getMessage());
    }

    @Test void whenOneTenderQuotesZeroOnlyTheFullOtherTenderIsAccepted() {
        var creditOnly = List.of(line("a", "10", "5", "0"));
        assertEquals(d("5.00"), engine.settle(creditOnly, "partial", d("5"), d("0")).total());
        assertThrows(IllegalArgumentException.class, () -> engine.settle(creditOnly, "partial", d("2"), d("0")));
        var checkOnly = List.of(line("a", "10", "0", "4"));
        assertEquals(d("4.00"), engine.settle(checkOnly, "partial", d("0"), d("4")).total());
        assertThrows(IllegalArgumentException.class, () -> engine.settle(checkOnly, "partial", d("0"), d("0")));
    }

    @Test void aLeftoverCentGoesToTheLargestRemainderNotTheFirstLine() {
        var lines = List.of(line("small", "1", "1", "0"), line("large", "2", "2", "0"));
        // 0.01 split 1:2 gives remainders 1/3 and 2/3 of a cent.
        var result = engine.settle(List.of(line("small", "1", "1", "1"), line("large", "2", "2", "2")),
                "partial", d("0.01"), d("2.99"));
        assertEquals(d("0.00"), result.lines().get(0).credit());
        assertEquals(d("0.01"), result.lines().get(1).credit());
        assertEquals(d("3.00"), engine.settle(lines, "credit", null, null).credit());
    }

    /**
     * Current behavior, reported as suspicious: each tender breaks ties by input order on its own, so the first of
     * two identical lines collects the spare cent of both and costs more than its own market value.
     */
    @Test void tiedRemaindersInBothTendersGoToTheSameLine() {
        var lines = List.of(line("a", "0.01", "0.01", "0.01"), line("b", "0.01", "0.01", "0.01"));
        var result = engine.settle(lines, "partial", d("0.01"), d("0.01"));
        assertEquals(d("0.02"), result.lines().get(0).cost());
        assertEquals(d("0.00"), result.lines().get(1).cost());
    }

    @Test void allocationsAlwaysReconcileToTheCentAndStayWithinEachQuote() {
        var random = new Random(20261219);
        for (int trial = 0; trial < 500; trial++) {
            var lines = new ArrayList<SettlementEngine.Line>();
            long allCredit = 0, allCheck = 0;
            for (int i = random.nextInt(8); i >= 0; i--) {
                long market = 1 + random.nextInt(100_000);
                long credit = random.nextLong(market + 1), check = random.nextLong(market + 1);
                allCredit += credit; allCheck += check;
                lines.add(new SettlementEngine.Line("l" + i, 1, cents(market), cents(credit), cents(check), i % 2 == 0));
            }
            if (allCredit == 0 || allCheck == 0) continue;
            var credit = cents(random.nextLong(allCredit + 1));
            var check = SettlementEngine.remainingCheck(cents(allCredit), cents(allCheck), credit);
            if (credit.add(check).signum() == 0) continue;
            var result = engine.settle(lines, "partial", credit, check);
            var creditSum = BigDecimal.ZERO;
            var checkSum = BigDecimal.ZERO;
            for (var allocation : result.lines()) {
                assertEquals(2, allocation.credit().scale());
                assertEquals(2, allocation.check().scale());
                assertTrue(allocation.credit().signum() >= 0 && allocation.check().signum() >= 0);
                assertTrue(allocation.credit().compareTo(allocation.line().credit()) <= 0, "trial " + trial);
                assertTrue(allocation.check().compareTo(allocation.line().check()) <= 0, "trial " + trial);
                creditSum = creditSum.add(allocation.credit());
                checkSum = checkSum.add(allocation.check());
            }
            assertEquals(0, creditSum.compareTo(credit), "trial " + trial);
            assertEquals(0, checkSum.compareTo(check), "trial " + trial);
        }
    }

    @Test void theResultCannotBeModifiedAndDoesNotFollowTheInputList() {
        var input = new ArrayList<>(List.of(line("a", "10", "5", "4")));
        var result = engine.settle(input, "credit", null, null);
        input.clear();
        assertEquals(1, result.lines().size());
        assertThrows(UnsupportedOperationException.class, () -> result.lines().clear());
    }
}
