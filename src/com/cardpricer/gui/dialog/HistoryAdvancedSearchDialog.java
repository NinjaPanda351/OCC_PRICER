package com.cardpricer.gui.dialog;

import javax.swing.*;
import java.awt.*;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** Builds a History search from labelled fields instead of requiring the person to know the search syntax. */
public final class HistoryAdvancedSearchDialog {
    private HistoryAdvancedSearchDialog() {}

    /**
     * Shows the dialog.
     *
     * @param parent  component used to position the dialog
     * @param current the search currently in the History box, shown for reference
     * @return the search text to use, or {@code null} if cancelled
     */
    public static String show(Component parent, String current) {
        JTextField words = new JTextField(24), phrase = new JTextField(24), excluded = new JTextField(24);
        JTextField customer = new JTextField(24), trader = new JTextField(24);
        JTextField from = new JTextField(10), to = new JTextField(10);
        JTextField minTotal = new JTextField(8), maxTotal = new JTextField(8), minCards = new JTextField(8), maxCards = new JTextField(8);
        JComboBox<String> payment = new JComboBox<>(new String[]{"Any", "Credit", "Check", "Partial", "Inventory"});
        JCheckBox fallbackPrice = new JCheckBox("Has a fallback (percentage) price"), tcgPrice = new JCheckBox("Has a TCGplayer condition price");
        words.setToolTipText("Every word must appear somewhere in the receipt, in any order");
        phrase.setToolTipText("This exact text must appear, for example a full card name");
        excluded.setToolTipText("Hide trades containing any of these words");
        from.setToolTipText("YYYY-MM-DD"); to.setToolTipText("YYYY-MM-DD");

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 4, 4, 8); c.anchor = GridBagConstraints.WEST; c.fill = GridBagConstraints.HORIZONTAL;
        int row = 0;
        if (current != null && !current.isBlank()) row = line(form, c, row, "Current search", new JLabel(current));
        row = line(form, c, row, "Receipt contains all words", words);
        row = line(form, c, row, "Exact phrase", phrase);
        row = line(form, c, row, "Does not contain", excluded);
        row = line(form, c, row, "Customer", customer);
        row = line(form, c, row, "Team member", trader);
        row = line(form, c, row, "Payment", payment);
        row = line(form, c, row, "Date from", pair(from, "to", to));
        row = line(form, c, row, "Total $ from", pair(minTotal, "to", maxTotal));
        row = line(form, c, row, "Number of cards", pair(minCards, "to", maxCards));
        row = line(form, c, row, "Condition prices", pair2(fallbackPrice, tcgPrice));
        c.gridx = 0; c.gridy = row; c.gridwidth = 2;
        JLabel tip = new JLabel("<html><span style='color:gray'>Leave a field empty to ignore it. Typed shortcuts also work in the search box:<br>"
                + "customer:smith  trader:ana  payment:check  date:2026-12  total&gt;100  cards&lt;=20  -word  \"exact phrase\"</span></html>");
        form.add(tip, c);

        while (true) {
            int choice = JOptionPane.showOptionDialog(parent, form, "Advanced History Search", JOptionPane.DEFAULT_OPTION,
                    JOptionPane.PLAIN_MESSAGE, null, new Object[]{"Search", "Clear search", "Cancel"}, "Search");
            if (choice == 1) return "";
            if (choice != 0) return null;
            String problem = validate(from, to, minTotal, maxTotal, minCards, maxCards);
            if (problem != null) { JOptionPane.showMessageDialog(parent, problem, "Check the search", JOptionPane.WARNING_MESSAGE); continue; }
            var terms = new ArrayList<String>();
            if (!words.getText().isBlank()) terms.add(words.getText().trim());
            if (!phrase.getText().isBlank()) terms.add(quote(phrase.getText().trim()));
            for (String word : excluded.getText().trim().split("\\s+")) if (!word.isBlank()) terms.add("-" + word);
            field(terms, "customer", customer.getText());
            field(terms, "trader", trader.getText());
            if (payment.getSelectedIndex() > 0) terms.add("payment:" + payment.getSelectedItem().toString().toLowerCase());
            if (!from.getText().isBlank()) terms.add("after:" + from.getText().trim());
            if (!to.getText().isBlank()) terms.add("before:" + to.getText().trim());
            if (fallbackPrice.isSelected()) terms.add("price:fallback");
            if (tcgPrice.isSelected()) terms.add("price:tcgplayer");
            number(terms, "total", ">=", minTotal.getText()); number(terms, "total", "<=", maxTotal.getText());
            number(terms, "cards", ">=", minCards.getText()); number(terms, "cards", "<=", maxCards.getText());
            return String.join(" ", terms);
        }
    }

    private static int line(JPanel form, GridBagConstraints c, int row, String label, JComponent input) {
        c.gridx = 0; c.gridy = row; c.gridwidth = 1; c.weightx = 0; form.add(new JLabel(label + ":"), c);
        c.gridx = 1; c.weightx = 1; form.add(input, c);
        return row + 1;
    }

    private static JPanel pair(JTextField first, String between, JTextField second) {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        panel.add(first); panel.add(new JLabel(between)); panel.add(second);
        return panel;
    }

    private static JPanel pair2(JComponent first, JComponent second) {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        panel.add(first); panel.add(second);
        return panel;
    }

    private static String quote(String text) { return "\"" + text.replace("\"", "") + "\""; }

    private static void field(List<String> terms, String name, String value) {
        if (!value.isBlank()) terms.add(name + ":" + (value.trim().contains(" ") ? quote(value.trim()) : value.trim()));
    }

    private static void number(List<String> terms, String name, String operator, String value) {
        if (!value.isBlank()) terms.add(name + operator + value.trim().replace("$", "").replace(",", ""));
    }

    private static String validate(JTextField from, JTextField to, JTextField minTotal, JTextField maxTotal, JTextField minCards, JTextField maxCards) {
        for (JTextField date : new JTextField[]{from, to}) {
            if (date.getText().isBlank()) continue;
            try { LocalDate.parse(date.getText().trim()); }
            catch (DateTimeParseException invalid) { return "Dates use the form YYYY-MM-DD, for example 2026-12-31."; }
        }
        for (JTextField amount : new JTextField[]{minTotal, maxTotal, minCards, maxCards}) {
            if (amount.getText().isBlank()) continue;
            try { new java.math.BigDecimal(amount.getText().trim().replace("$", "").replace(",", "")); }
            catch (NumberFormatException invalid) { return "\"" + amount.getText().trim() + "\" is not a number."; }
        }
        return null;
    }
}
