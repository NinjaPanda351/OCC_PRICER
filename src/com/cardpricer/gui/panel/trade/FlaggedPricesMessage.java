package com.cardpricer.gui.panel.trade;

import java.awt.Dimension;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;

/** The list of flagged prices shown before saving. It scrolls, so the dialog's buttons stay on screen. */
public final class FlaggedPricesMessage {
    private FlaggedPricesMessage() {}

    static final int MAX_LIST_HEIGHT = 320;

    public static JComponent create(List<TradeFlags.Flag> flags) {
        var list = new StringBuilder("<html><div style='width:420px'><ul>");
        for (var flag : flags)
            list.append("<li>").append(escape(flag.cardName())).append(": ").append(escape(flag.reason())).append("</li>");
        list.append("</ul></div></html>");

        var scroll = new JScrollPane(new JLabel(list.toString()),
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        Dimension content = scroll.getPreferredSize();
        int scrollbar = scroll.getVerticalScrollBar().getPreferredSize().width;
        scroll.setPreferredSize(new Dimension(content.width + scrollbar, Math.min(content.height, MAX_LIST_HEIGHT)));

        var message = new JPanel(new java.awt.BorderLayout(0, 8));
        message.add(new JLabel(flags.size() + (flags.size() == 1 ? " card has a price" : " cards have prices")
                + " worth a second look:"), java.awt.BorderLayout.NORTH);
        message.add(scroll, java.awt.BorderLayout.CENTER);
        message.setBorder(BorderFactory.createEmptyBorder());
        return message;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
