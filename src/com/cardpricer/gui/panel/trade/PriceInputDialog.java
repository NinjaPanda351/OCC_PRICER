package com.cardpricer.gui.panel.trade;

import com.cardpricer.model.Card;
import com.cardpricer.model.ParsedCode;
import com.cardpricer.util.PosMoneyField;
import com.cardpricer.util.SecretLair;

import javax.swing.*;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.math.BigDecimal;
import java.util.Locale;

/** POS-style price entry, and the messages that explain why a price is being asked for. */
public final class PriceInputDialog {
    private PriceInputDialog() {}

    /**
     * Shows a POS-style price entry dialog over the active window, or {@code fallbackOwner} if there is none.
     *
     * @param guard ignore keys still being typed, see {@link QuietKeyGate}
     * @return the entered price, or {@code null} if the person cancelled
     */
    public static BigDecimal show(Window fallbackOwner, String title, String message, boolean guard) {
        PosMoneyField field = new PosMoneyField();
        field.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && field.isShowing()) {
                SwingUtilities.invokeLater(field::requestFocusInWindow);
            }
        });
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.add(new JLabel("<html>" + message.replace("\n", "<br>") + "</html>"), BorderLayout.NORTH);
        panel.add(field, BorderLayout.CENTER);
        Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        int result = QuietKeyGate.during(guard, () -> JOptionPane.showConfirmDialog(active != null ? active : fallbackOwner, panel,
                title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE));
        return result == JOptionPane.OK_OPTION ? field.getValue() : null;
    }

    public static String notFoundMessage(ParsedCode parsed) {
        return String.format(Locale.ROOT, "Card %s %s not found in Scryfall.", parsed.setCode, parsed.collectorNumber)
                + "\nEnter manual price:";
    }

    /** For a looked-up card without a price in the finish typed with its code. */
    public static String unlistedPriceMessage(Card card, String finish, String suggestion) {
        boolean isFoil = "F".equals(finish) || "E".equals(finish) || "S".equals(finish);
        String finishType = "E".equals(finish) ? "etched"
                : "S".equals(finish) ? "surge foil"
                : isFoil ? "foil" : "normal";
        return String.format(Locale.ROOT, "Card '%s' has no %s price listed.", card.getName(), finishType)
                + "\nEnter manual price:<br>" + suggestion;
    }

    /** For an imported or price-checked card, which is left out if the person cancels. */
    public static String neededPriceMessage(Card card, String finish, String suggestion) {
        String finishName = switch (finish) { case "F" -> "foil"; case "E" -> "etched"; case "S" -> "surge foil"; default -> "normal"; };
        String reason = SecretLair.needsLookUp(card, finish) ? SecretLair.LOOK_UP : "No price is listed.";
        return card.getName() + " (" + finishName + ", "
                + card.getSetCode() + " " + card.getCollectorNumber() + ")\n" + reason + "\n"
                + suggestion
                + "\nEnter price, or Cancel to leave this card out:";
    }
}
