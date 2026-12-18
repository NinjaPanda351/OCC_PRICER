package com.cardpricer.gui.panel.trade;

import com.cardpricer.util.CardConstants;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

/** Alt+1..Alt+5 on the trade table set the condition of the selected rows to NM, LP, MP, HP, DMG. */
public final class ConditionShortcuts {
    private ConditionShortcuts() {}

    public static void install(JTable table, TradeTableModel model) {
        for (int i = 0; i < CardConstants.CONDITIONS.length; i++) {
            String condition = CardConstants.CONDITIONS[i];
            String key = "setCondition" + condition;
            int keyCode = KeyEvent.VK_1 + i;
            table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(keyCode, InputEvent.ALT_DOWN_MASK), key);
            table.getActionMap().put(key, new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { apply(table, model, condition); }
            });
        }
    }

    static void apply(JTable table, TradeTableModel model, String condition) {
        if (table.isEditing()) return;
        int[] viewRows = table.getSelectedRows();
        if (viewRows.length == 0 && table.getSelectedRow() >= 0) viewRows = new int[]{table.getSelectedRow()};
        int[] modelRows = new int[viewRows.length];
        for (int i = 0; i < viewRows.length; i++) modelRows[i] = table.convertRowIndexToModel(viewRows[i]);
        model.setConditions(modelRows, condition);
    }
}
