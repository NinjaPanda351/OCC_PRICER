package com.cardpricer.gui.panel;

import com.cardpricer.model.TradeDraft;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RequiredTradeDetailsTest {
    private static List<String> missing(String payment, String check) {
        return TradePanel.missingDetails(new TradeDraft(UUID.randomUUID(), 1, "", "", "", "", payment,
                BigDecimal.ZERO, new BigDecimal(check), List.of()));
    }

    @Test
    void identificationIsRequiredOnlyWhenACheckIsPaid() {
        var everything = List.of("Team member", "Customer", "Driver's license", "Check number");
        assertEquals(everything, missing("check", "0"));
        assertEquals(everything, missing("partial", "5.00"));
        assertEquals(List.of("Team member", "Customer"), missing("partial", "0"));
        assertEquals(List.of("Team member", "Customer"), missing("credit", "0"));
        assertEquals(List.of("Team member"), missing("inventory", "0"));
    }
}
