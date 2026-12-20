package com.cardpricer.gui.panel.trade;

import com.cardpricer.model.TradeItem;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;

/**
 * Renders table cells with a gold background for rows whose payout came from a bounty override.
 * For tables showing a {@link TradeTableModel}.
 */
public final class BountyAwareRenderer extends DefaultTableCellRenderer {
    @Override
    public Component getTableCellRendererComponent(JTable table, Object value,
            boolean isSelected, boolean hasFocus, int row, int column) {
        Component c = super.getTableCellRendererComponent(
                table, value, isSelected, hasFocus, row, column);
        setToolTipText(null);
        var tableModel = (TradeTableModel) table.getModel();
        if (table.convertColumnIndexToModel(column) == 3) {
            int line = table.convertRowIndexToModel(row);
            var quote = line >= 0 && line < tableModel.getRowCount() ? tableModel.quoteAt(line) : null;
            if (quote != null && quote.basis() != com.cardpricer.pricing.ConditionPricing.Basis.NEAR_MINT) {
                if (quote.flagged()) setText(getText() + "  \u26A0");
                setToolTipText("<html><div style='width:280px'>" + (quote.flagged() ? "<b>Check this price.</b><br>" : "") + quote.note() + "</div></html>");
            }
        }
        if (table.convertColumnIndexToModel(column) == 5) {
            int line = table.convertRowIndexToModel(row);
            if (line >= 0 && line < tableModel.getRowCount()) {
                TradeItem item = tableModel.items().get(line);
                String condition = tableModel.conditions().get(line);
                boolean manual = item.getManualPrice() != null && condition.equals(item.getManualCondition());
                var evidence = com.cardpricer.pricing.PriceEvidence.of(item.getCard(), item.getFinishType(), manual);
                var conditionQuote = tableModel.quoteAt(line);
                String conditionNote = conditionQuote == null || conditionQuote.basis() == com.cardpricer.pricing.ConditionPricing.Basis.NEAR_MINT
                        ? "" : "<br><br><b>Condition price</b><br>" + conditionQuote.note();
                String buy = TradeFlags.buyRateReason(tableModel.payouts().get(line) == null ? null
                        : tableModel.payouts().get(line).creditPayout(), com.cardpricer.pricing.CardKingdomPrices.shared().retail(item.getCard(), item.getFinishType()));
                String buyNote = buy == null ? "" : "<br><br><b>" + buy + "</b>";
                setToolTipText("<html><div style='width:280px'>" + evidence.html() + conditionNote + buyNote + "</div></html>");
                if (evidence.warns() || buy != null) setText(getText() + "  \u26A0");
            }
        }
        if (!isSelected) {
            int modelRow = table.convertRowIndexToModel(row);
            var rowPayouts = tableModel.payouts();
            if (modelRow >= 0 && modelRow < rowPayouts.size()
                    && rowPayouts.get(modelRow) != null
                    && rowPayouts.get(modelRow).isBounty()) {
                c.setBackground(new Color(42, 122, 122));
                c.setForeground(Color.WHITE);
            } else {
                c.setBackground(table.getBackground());
                c.setForeground(table.getForeground());
            }
        }
        return c;
    }
}
