package com.cardpricer.service;

import com.cardpricer.model.Card;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;

class PriceComparisonTest {
    private static Card bolt() {
        var card = new Card("Lightning Bolt", "M10", "146");
        card.setPrice("4.00");card.setTcgplayerIds("32656", "");
        return card;
    }
    private static TcgConditionPrices tcg() {
        var prices = new TcgConditionPrices(java.nio.file.Path.of("unused"), url -> { throw new AssertionError("No network: " + url); });
        prices.useSetIds(Map.of("M10", 68));
        prices.use(68, Map.of(32656L, List.of(new TcgConditionPrices.Sku("LP", "Normal", new BigDecimal("2.50"), new BigDecimal("2.10"), null, 9))));
        return prices;
    }

    @Test void showsEverySourceSideBySide() {
        var rows = PriceComparison.build(bolt(), "", "LP", new BigDecimal("4.00"), (c, f) -> tcg().find(c, f, "LP"), (c, f) -> Optional.of(new BigDecimal("4.49")));
        assertEquals(4, rows.size());
        assertEquals("$4.00", rows.get(0).text());
        assertEquals("TCGplayer LP market", rows.get(1).label());assertEquals("$2.50", rows.get(1).text());
        assertEquals("$2.10", rows.get(2).text());
        assertEquals("$4.49", rows.get(3).text());assertNull(rows.get(3).tooltip());
    }

    @Test void missingSourcesShowADashWithTheReason() {
        var rows = PriceComparison.build(bolt(), "", "MP", new BigDecimal("4.00"), (c, f) -> tcg().find(c, f, "MP"), (c, f) -> Optional.empty());
        assertEquals("—", rows.get(1).text());assertTrue(rows.get(1).tooltip().contains("MP"));
        assertEquals("—", rows.get(3).text());assertNotNull(rows.get(3).tooltip());
    }
}
