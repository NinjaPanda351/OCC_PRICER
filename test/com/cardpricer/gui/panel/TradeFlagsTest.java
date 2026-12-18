package com.cardpricer.gui.panel;

import com.cardpricer.gui.panel.trade.TradeFlags;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class TradeFlagsTest {
    private static TradeFlags.Flag flag(int row) { return new TradeFlags.Flag(row, "c" + row, "r"); }

    @Test
    void buyRateFlagsCreditAboveRetail() {
        assertEquals("Credit offer $5.00 is above Card Kingdom retail $4.50",
                TradeFlags.buyRateReason(new BigDecimal("5"), Optional.of(new BigDecimal("4.5"))));
        assertNull(TradeFlags.buyRateReason(new BigDecimal("4.50"), Optional.of(new BigDecimal("4.5"))));
        assertNull(TradeFlags.buyRateReason(new BigDecimal("9"), Optional.empty()));
        assertNull(TradeFlags.buyRateReason(null, Optional.of(BigDecimal.ONE)));
    }

    @Test
    void reasonsJoinOnlyWhatApplies() {
        assertEquals("", TradeFlags.reasons(null, null, null));
        assertEquals("x", TradeFlags.reasons(null, null, "x"));
    }

    @Test
    void nextCyclesThroughFlaggedRows() {
        var flags = List.of(flag(1), flag(4));
        assertEquals(1, TradeFlags.next(flags, -1));
        assertEquals(4, TradeFlags.next(flags, 1));
        assertEquals(1, TradeFlags.next(flags, 4));
        assertEquals(-1, TradeFlags.next(List.of(), 0));
    }

    @Test
    void summaryText() {
        assertEquals("", TradeFlags.summary(0));
        assertTrue(TradeFlags.summary(1).endsWith("1 card needs a look"));
        assertTrue(TradeFlags.summary(3).endsWith("3 cards need a look"));
    }
}
