package com.cardpricer.gui.panel.files;

import com.cardpricer.util.AppTheme;
import javax.swing.*;
import java.awt.*;

/** Finds and highlights text inside the receipt preview. */
final class ReceiptFindBar {

    private final JTextArea historyPreviewArea;
    private final JPanel component;
    private JTextField receiptFindField;
    private JLabel receiptFindCount;
    private final java.util.List<int[]> receiptMatches = new java.util.ArrayList<>();
    private int receiptMatchIndex = -1;

    ReceiptFindBar(JTextArea preview) {
        historyPreviewArea = preview;
        component = createBar();
    }

    JPanel component() { return component; }

    private JPanel createBar() {
        JPanel bar = new JPanel(new BorderLayout(6, 0));
        receiptFindField = new JTextField();
        receiptFindField.putClientProperty("JTextField.placeholderText", "Find in this receipt");
        receiptFindField.putClientProperty("JTextField.showClearButton", true);
        receiptFindField.setToolTipText("Enter: next match   Shift+Enter: previous match   Esc: clear");
        receiptFindField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { refresh(true); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { refresh(true); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) {}
        });
        receiptFindField.addActionListener(e -> stepReceiptMatch((e.getModifiers() & java.awt.event.ActionEvent.SHIFT_MASK) != 0 ? -1 : 1));
        receiptFindField.getInputMap().put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, java.awt.event.InputEvent.SHIFT_DOWN_MASK), "prevMatch");
        receiptFindField.getActionMap().put("prevMatch", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { stepReceiptMatch(-1); }
        });
        receiptFindField.getInputMap().put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), "clearFind");
        receiptFindField.getActionMap().put("clearFind", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { receiptFindField.setText(""); }
        });
        receiptFindCount = AppTheme.mutedLabel(" ");
        JButton previous = new JButton("▲"), next = new JButton("▼");
        previous.setToolTipText("Previous match (Shift+Enter)"); next.setToolTipText("Next match (Enter)");
        previous.addActionListener(e -> stepReceiptMatch(-1)); next.addActionListener(e -> stepReceiptMatch(1));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        controls.add(receiptFindCount); controls.add(previous); controls.add(next);
        bar.add(receiptFindField, BorderLayout.CENTER);
        bar.add(controls, BorderLayout.EAST);
        // Ctrl+F (Cmd+F on a Mac) anywhere in History jumps to this box.
        KeyStroke find = KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F, System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac")
                ? java.awt.event.InputEvent.META_DOWN_MASK : java.awt.event.InputEvent.CTRL_DOWN_MASK);
        historyPreviewArea.getInputMap(JComponent.WHEN_FOCUSED).put(find, "findInReceipt");
        historyPreviewArea.getActionMap().put("findInReceipt", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { receiptFindField.requestFocusInWindow(); receiptFindField.selectAll(); }
        });
        return bar;
    }

    void refresh(boolean restart) {
        var highlighter = historyPreviewArea.getHighlighter();
        highlighter.removeAllHighlights();
        receiptMatches.clear();
        String needle = receiptFindField.getText().toLowerCase(java.util.Locale.ROOT);
        if (restart) receiptMatchIndex = -1;
        if (!needle.isEmpty()) {
            String haystack = historyPreviewArea.getText().toLowerCase(java.util.Locale.ROOT);
            for (int at = haystack.indexOf(needle); at >= 0; at = haystack.indexOf(needle, at + needle.length()))
                receiptMatches.add(new int[]{at, at + needle.length()});
        }
        var others = new javax.swing.text.DefaultHighlighter.DefaultHighlightPainter(new Color(255, 214, 0, 110));
        try { for (int[] match : receiptMatches) highlighter.addHighlight(match[0], match[1], others); }
        catch (javax.swing.text.BadLocationException ignored) { /* the text changed underneath us; the next refresh repairs it */ }
        if (needle.isEmpty()) receiptFindCount.setText(" ");
        else if (receiptMatches.isEmpty()) receiptFindCount.setText("No matches");
        else stepReceiptMatch(restart ? 1 : 0);
    }

    private void stepReceiptMatch(int direction) {
        if (receiptMatches.isEmpty()) return;
        int count = receiptMatches.size();
        receiptMatchIndex = receiptMatchIndex < 0 ? (direction < 0 ? count - 1 : 0) : Math.floorMod(receiptMatchIndex + direction, count);
        int[] match = receiptMatches.get(receiptMatchIndex);
        receiptFindCount.setText((receiptMatchIndex + 1) + " of " + count);
        try {
            // Re-paint every match softly, then the current one strongly.
            var highlighter = historyPreviewArea.getHighlighter();
            highlighter.removeAllHighlights();
            var soft = new javax.swing.text.DefaultHighlighter.DefaultHighlightPainter(new Color(255, 214, 0, 110));
            var current = new javax.swing.text.DefaultHighlighter.DefaultHighlightPainter(new Color(255, 140, 0, 200));
            for (int i = 0; i < count; i++) highlighter.addHighlight(receiptMatches.get(i)[0], receiptMatches.get(i)[1], i == receiptMatchIndex ? current : soft);
            var area = historyPreviewArea.modelToView2D(match[0]);
            if (area != null) historyPreviewArea.scrollRectToVisible(new Rectangle(0, (int) area.getY() - 40, 1, (int) area.getHeight() + 80));
        } catch (javax.swing.text.BadLocationException ignored) { /* receipt changed while searching */ }
    }
}
