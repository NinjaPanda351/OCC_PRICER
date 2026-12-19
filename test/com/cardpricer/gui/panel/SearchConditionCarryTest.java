package com.cardpricer.gui.panel;

import com.cardpricer.gui.panel.trade.TradeTableModel;
import com.cardpricer.model.Card;
import com.cardpricer.service.TradeSessionService;
import javax.swing.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SearchConditionCarryTest {
    private static Object field(TradePanel panel, String name) {
        try {
            var field = TradePanel.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(panel);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    @Test void searchConditionIsUsedForThatCardOnly() throws Exception {
        var panel = new TradePanel[1];
        Card card = new Card("Card", "TDM", "1");
        card.setRarity("rare");
        card.setPrice("10.00");
        try {
            SwingUtilities.invokeAndWait(() -> {
                panel[0] = new TradePanel();
                panel[0].takeSearchResult(card, "", "LP");
            });
            SwingUtilities.invokeAndWait(() -> {
                var combo = (JComboBox<?>) field(panel[0], "workingConditionCombo");
                assertEquals("LP", combo.getSelectedItem(), "kept while the searched code is in the field");
                try {
                    var submit = TradePanel.class.getDeclaredMethod("submitPreview");
                    submit.setAccessible(true);
                    submit.invoke(panel[0]);
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                assertEquals("LP", ((TradeTableModel) field(panel[0], "tableModel")).getValueAt(0, 3));
                assertEquals("NM", combo.getSelectedItem());
                panel[0].takeSearchResult(card, "", "MP");
                ((JTextField) field(panel[0], "cardCodeField")).setText("TDM 2");
            });
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("NM", ((JComboBox<?>) field(panel[0], "workingConditionCombo")).getSelectedItem());
                ((JTextField) field(panel[0], "cardCodeField")).setText("tdm 1 hp");
            });
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("HP", ((JComboBox<?>) field(panel[0], "workingConditionCombo")).getSelectedItem());
                ((JTextField) field(panel[0], "cardCodeField")).setText("tdm 1");
            });
            SwingUtilities.invokeAndWait(() ->
                    assertEquals("NM", ((JComboBox<?>) field(panel[0], "workingConditionCombo")).getSelectedItem()));
        } finally {
            SwingUtilities.invokeAndWait(() -> { panel[0].disposeResources(); TradeSessionService.clearAutosave(); });
        }
    }
}
