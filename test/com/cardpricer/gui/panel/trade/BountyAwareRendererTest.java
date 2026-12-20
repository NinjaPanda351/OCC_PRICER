package com.cardpricer.gui.panel.trade;

import com.cardpricer.model.Card;
import com.cardpricer.model.TradeItem;
import org.junit.jupiter.api.Test;

import javax.swing.JTable;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class BountyAwareRendererTest {
    @Test void aPlainRowKeepsTheTableColoursAndShowsPriceEvidence() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var model = new TradeTableModel();
            Card card = new Card("Sol Ring", "CMM", "100");
            card.setRarity("rare"); card.setPrice("4.50");
            model.addTrade(new TradeItem(card, false, 1), "NM", new BigDecimal("4.50"));
            var table = new JTable(model);
            table.setBackground(Color.PINK);
            var renderer = new BountyAwareRenderer();
            var cell = renderer.getTableCellRendererComponent(table, "$4.50", false, false, 0, 5);
            assertEquals(Color.PINK, cell.getBackground());
            assertNotNull(renderer.getToolTipText());
            renderer.getTableCellRendererComponent(table, "Sol Ring", false, false, 0, 2);
            assertNull(renderer.getToolTipText(), "a tooltip must not carry over to the next cell");
        });
    }
}
