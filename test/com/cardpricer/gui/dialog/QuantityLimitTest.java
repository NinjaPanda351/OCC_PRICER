package com.cardpricer.gui.dialog;

import com.cardpricer.model.*;
import com.cardpricer.catalog.ProviderCardMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class QuantityLimitTest {
    @Test void pasteImportRejectsQuantitiesOverTheLineLimit() {
        assertEquals(9_999, PasteImportDialog.parseMoxfieldLine("9999 Opt (TDM) 3").size());
        assertTrue(PasteImportDialog.parseMoxfieldLine("10000 Opt (TDM) 3").isEmpty());
        assertTrue(PasteImportDialog.parseMoxfieldLine("99999999999999 Opt (TDM) 3").isEmpty());
    }

    @Test void aTotalThatOverflowsCannotBeApprovedButStillLoads() {
        Card card = new Card("Opt", "TDM", "3");
        card.setProviderId("id");
        var lines = new ArrayList<TradeLine>();
        for (int i = 0; i < 3; i++) lines.add(new TradeLine(UUID.randomUUID(), card.identity(),
                ProviderCardMapper.toJson(card).toString(), Finish.NORMAL, Condition.NM, 999_999_999,
                BigDecimal.ONE, new BigDecimal("1.00"), new BigDecimal("0.5"), new BigDecimal("0.4")));
        var draft = new TradeDraft(UUID.randomUUID(), 1, "a", "b", "", "", "credit",
                BigDecimal.ZERO, BigDecimal.ZERO, List.copyOf(lines));
        var loaded = TradeDraft.fromJson(new org.json.JSONObject(draft.toJson().toString()));
        assertEquals(999_999_999, loaded.lines().getFirst().item().getQuantity());
        assertThrows(IllegalArgumentException.class, loaded::validateForApproval);
    }
}
