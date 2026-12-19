package com.cardpricer.gui.panel;

import com.cardpricer.gui.panel.trade.ConditionShortcuts;
import com.cardpricer.gui.panel.trade.TradeTableModel;
import com.cardpricer.model.Card;
import com.cardpricer.model.TradeItem;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class ConditionShortcutsTest {
    private static TradeItem item(String n) {
        Card c = new Card("Card " + n, "TST", n); c.setRarity("rare"); c.setPrice("10.00");
        return new TradeItem(c, false, 1);
    }

    @Test void workingConditionAppliesToSingleAddsOnly() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var model = new TradeTableModel();
            assertEquals("NM", model.getWorkingCondition());
            model.addTradeAtWorkingCondition(item("1"), new BigDecimal("10.00"));
            assertEquals("NM", model.getValueAt(0, 3));
            model.setValueAt("LP", 0, 3);
            assertEquals("NM", model.getWorkingCondition(), "editing a row must not affect new cards");
            model.setWorkingCondition("LP");
            model.addTradeAtWorkingCondition(item("2"), new BigDecimal("10.00"));
            assertEquals("LP", model.getValueAt(1, 3));
            assertEquals(model.priceAt(0), model.priceAt(1));
            // restore/paste path keeps its own condition
            model.addTrade(item("3"), "NM", new BigDecimal("10.00"));
            assertEquals("NM", model.getValueAt(2, 3));
            model.setWorkingCondition("NM");
            model.addTradeAtWorkingCondition(item("4"), new BigDecimal("10.00"));
            assertEquals("NM", model.getValueAt(3, 3));
            assertEquals(new BigDecimal("10.00"), model.priceAt(3));
        });
    }

    @Test void altDigitShortcutSetsSelectedRows() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var model = new TradeTableModel();
            for (int i = 1; i <= 3; i++) model.addTrade(item("" + i), "NM", new BigDecimal("10.00"));
            JTable table = new JTable(model);
            ConditionShortcuts.install(table, model);
            table.setRowSelectionInterval(0, 1);
            Object key = table.getInputMap(JComponent.WHEN_FOCUSED)
                    .get(KeyStroke.getKeyStroke(KeyEvent.VK_3, InputEvent.ALT_DOWN_MASK));
            assertNotNull(key);
            table.getActionMap().get(key).actionPerformed(new ActionEvent(table, 0, "x"));
            assertEquals("MP", model.getValueAt(0, 3));
            assertEquals("MP", model.getValueAt(1, 3));
            assertEquals("NM", model.getValueAt(2, 3));
            assertEquals("NM", model.getWorkingCondition());
        });
    }
}
