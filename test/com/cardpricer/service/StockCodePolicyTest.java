package com.cardpricer.service;

import com.cardpricer.model.Card;
import com.cardpricer.model.Finish;
import com.cardpricer.model.TradeItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

/** Cases beyond {@link StockCodeGoldenTest}: fallbacks and which lines may share a stock code. */
class StockCodePolicyTest {

    private static TradeItem item(String set, String number, String finish) {
        return item("Example", set, number, finish);
    }

    private static TradeItem item(String name, String set, String number, String finish) {
        return new TradeItem(new Card(name, set, number), !finish.isEmpty(), 1, finish);
    }

    private static boolean canShare(TradeItem first, TradeItem second) {
        boolean result = StockCodePolicy.canShare(first, second, PosProfile.OCC);
        assertEquals(result, StockCodePolicy.canShare(second, first, PosProfile.OCC), "order must not matter");
        return result;
    }

    @ParameterizedTest
    @CsvSource({
        "pm15, 12a, PM15 12aF, false",   // not a promo-style number
        "pzzz, 12,  PZZZ 12F,  false",   // no such base set
        "plst, 5,   PLST 5F,   false",   // no original printing in the number
        "plst, -5,  PLST -5F,  false",
        "pm15, 12S, M15 12F,   true",
        "pm15, 12p★, M15 12F,  true",
    })
    void promoAndListFallbacks(String set, String number, String code, boolean alias) {
        assertEquals(new StockCodePolicy.StockCode(code, alias),
                StockCodePolicy.of(new Card("Example", set, number), Finish.FOIL, PosProfile.OCC));
    }

    @Test
    void differentCodesNeverShare() {
        assertFalse(canShare(item("mkm", "1", ""), item("mkm", "2", "")));
        assertFalse(canShare(item("mkm", "1", ""), item("mkm", "1", "F")));
    }

    @Test
    void theSamePrintingShares() {
        assertTrue(canShare(item("mkm", "1", "F"), item("mkm", "1", "F")));
    }

    @Test
    void anotherLanguageWithTheSameCodeDoesNotShare() {
        TradeItem japanese = item("mkm", "1", "");
        japanese.getCard().setLanguage("ja");
        assertFalse(canShare(item("mkm", "1", ""), japanese));
    }

    @Test
    void promoSharesWithItsBaseFoilOnlyForTheSameNameAndLanguage() {
        TradeItem base = item("m15", "12", "F");
        assertTrue(canShare(item("pm15", "12s", ""), base));
        assertFalse(canShare(item("Other", "pm15", "12s", ""), base));
        TradeItem japanese = item("pm15", "12s", "");
        japanese.getCard().setLanguage("ja");
        assertFalse(canShare(japanese, base));
    }

    @Test
    void listReprintSharesWithItsOriginalInTheSameFinish() {
        assertTrue(canShare(item("plst", "MMQ-81", "F"), item("mmq", "81", "F")));
        assertFalse(canShare(item("Other", "plst", "MMQ-81", "F"), item("mmq", "81", "F")));
        // Both codes are "40K 12S", but the finishes differ, so the List alias does not apply.
        assertFalse(canShare(item("plst", "40K-12★", "F"), item("40k", "12★", "S")));
    }

    @Test
    void starPrintingSharesWithThePlainNumber() {
        assertTrue(canShare(item("10e", "100★", "F"), item("10e", "100", "F")));
        assertFalse(canShare(item("Other", "10e", "100★", "F"), item("10e", "100", "F")));
    }
}
