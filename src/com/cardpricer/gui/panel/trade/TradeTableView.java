package com.cardpricer.gui.panel.trade;

import com.cardpricer.gui.CardImagePopup;
import com.cardpricer.gui.WrapLayout;
import com.cardpricer.gui.dialog.CardLightbox;
import com.cardpricer.gui.panel.PreferencesPanel;
import com.cardpricer.model.Card;
import com.cardpricer.model.TradeItem;
import com.cardpricer.util.AppTheme;
import com.cardpricer.util.CardConstants;
import com.cardpricer.util.PosMoneyField;

import javax.swing.*;
import javax.swing.event.ChangeEvent;
import javax.swing.event.TableColumnModelEvent;
import javax.swing.event.TableColumnModelListener;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.util.prefs.Preferences;

/**
 * The "Trade items" area: the table, its editors, sorting, column widths, menu, keys and card-art hover.
 * It edits cells of the model it is given; everything else about the trade is asked of the {@link Host}.
 */
public final class TradeTableView extends JPanel {

    /** What the table asks of the trade screen. */
    public interface Host {
        Window window();
        void focusCodeField();
        void duplicateSelected();
        void openSearch();
        void removeSelected();
        void changeRate();
        void selectAll(boolean selected);
        /** @return false if the card has no price in {@code finish} and none was entered */
        boolean ensureFinishPrice(TradeItem item, String finish);
    }

    // Old keys also contained automatic layout widths; start from the original proportions.
    private static final String COLUMN_WIDTH_PREF = "trade.table.manual.col.";

    /**
     * Comparator for price columns that parses {@code "$1.23"}-style strings into
     * {@link BigDecimal} values for numeric ordering. Falls back to lexicographic
     * comparison if parsing fails.
     */
    private static final java.util.Comparator<String> PRICE_COMPARATOR = (s1, s2) -> {
        try {
            BigDecimal p1 = new BigDecimal(s1.replace("$", "").replace(",", "").trim());
            BigDecimal p2 = new BigDecimal(s2.replace("$", "").replace(",", "").trim());
            return p1.compareTo(p2);
        } catch (Exception e) {
            return s1.compareTo(s2);
        }
    };

    /** Lazy-initialized hover image popup. */
    private CardImagePopup imagePopup;

    /** Sets up {@code cardTable}, which shows {@code tableModel}, and lays out the area around it. */
    public TradeTableView(JTable cardTable, TradeTableModel tableModel, Host host) {
        super(new BorderLayout(10, 10));

        AppTheme.styleTable(cardTable);
        cardTable.setFont(cardTable.getFont().deriveFont(14f));
        cardTable.getColumnModel().getColumn(0).setPreferredWidth(40);  // Checkbox
        cardTable.getColumnModel().getColumn(1).setPreferredWidth(120); // Code
        cardTable.getColumnModel().getColumn(2).setPreferredWidth(280); // Card Name
        cardTable.getColumnModel().getColumn(3).setPreferredWidth(80);  // Condition
        cardTable.getColumnModel().getColumn(4).setPreferredWidth(60);  // Qty
        cardTable.getColumnModel().getColumn(5).setPreferredWidth(100); // Unit Price
        cardTable.getColumnModel().getColumn(6).setPreferredWidth(100); // Total
        cardTable.getColumnModel().getColumn(7).setPreferredWidth(110); // Rate

        cardTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        cardTable.setToolTipText("Ctrl-click or Shift-click to highlight multiple cards. Alt+1..Alt+5 set condition NM/LP/MP/HP/DMG on selected rows. Remove selected removes highlighted or checked cards.");
        ConditionShortcuts.install(cardTable, tableModel);

        // Show card art only while hovering over the Card Name column.
        cardTable.addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int row = cardTable.rowAtPoint(e.getPoint());
                int column = cardTable.columnAtPoint(e.getPoint());
                if (row < 0 || column < 0 || cardTable.convertColumnIndexToModel(column) != 2) {
                    hideCardImage();
                    return;
                }
                int modelRow = cardTable.convertRowIndexToModel(row);
                String url = modelRow >= 0 && modelRow < tableModel.items().size()
                        ? tableModel.items().get(modelRow).getCard().getImageUrl() : null;
                if (url == null || url.isBlank()) {
                    hideCardImage();
                    return;
                }
                imagePopup(host).show(url, e.getLocationOnScreen());
            }
            @Override
            public void mouseDragged(MouseEvent e) { hideCardImage(); }
        });
        cardTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseExited(MouseEvent e) { hideCardImage(); }
        });

        // Enable table sorting with 3-state cycle: asc → desc → insertion order
        javax.swing.table.TableRowSorter<DefaultTableModel> sorter =
                new javax.swing.table.TableRowSorter<>(tableModel) {
            @Override
            public void toggleSortOrder(int column) {
                java.util.List<? extends javax.swing.RowSorter.SortKey> keys = getSortKeys();
                if (!keys.isEmpty()
                        && keys.get(0).getColumn() == column
                        && keys.get(0).getSortOrder() == javax.swing.SortOrder.DESCENDING) {
                    setSortKeys(null); // third click → back to insertion order
                } else {
                    super.toggleSortOrder(column); // first click asc, second click desc
                }
            }
        };
        cardTable.setRowSorter(sorter);

        // Natural sort for Code column (col 1): "TDM 2" before "TDM 11"
        sorter.setComparator(1, NaturalOrder.COMPARATOR);
        // Numeric price comparator for Unit Price (col 5) and Total (col 6)
        sorter.setComparator(5, PRICE_COMPARATOR);
        sorter.setComparator(6, PRICE_COMPARATOR);
        sorter.setSortable(7, false);

        // Set up condition dropdown
        JComboBox<String> conditionCombo = new JComboBox<>(CardConstants.CONDITIONS);
        DefaultCellEditor conditionEditor = new DefaultCellEditor(conditionCombo) {
            @Override
            public boolean stopCellEditing() {
                boolean result = super.stopCellEditing();
                if (result) {
                    // Auto-focus search bar after condition change
                    SwingUtilities.invokeLater(host::focusCodeField);
                }
                return result;
            }
        };
        cardTable.getColumnModel().getColumn(3).setCellEditor(conditionEditor);

        // Set up Qty column editor with validation
        JTextField qtyField = new JTextField();
        qtyField.setHorizontalAlignment(JTextField.CENTER);
        DefaultCellEditor qtyEditor = new DefaultCellEditor(qtyField) {
            @Override
            public Component getTableCellEditorComponent(JTable table, Object value,
                                                         boolean isSelected, int row, int column) {
                JTextField editor = (JTextField) super.getTableCellEditorComponent(
                        table, value, isSelected, row, column);
                editor.selectAll(); // Select all text when editing
                original = String.valueOf(value);
                return editor;
            }

            /** A saved line over the limit may be left as it is. */
            private String original = "";

            @Override
            public Object getCellEditorValue() {
                String value = (String) super.getCellEditorValue();
                try {
                    return Integer.parseInt(value.trim());
                } catch (NumberFormatException e) {
                    return 1;
                }
            }

            @Override
            public boolean stopCellEditing() {
                String value = (String) super.getCellEditorValue();
                try {
                    int qty = Integer.parseInt(value.trim());
                    if (qty > TradeItem.MAX_QUANTITY && !value.trim().equals(original)) {
                        JOptionPane.showMessageDialog(host.window(),
                                "Quantity can be at most " + TradeItem.MAX_QUANTITY + " per line",
                                "Invalid Quantity",
                                JOptionPane.WARNING_MESSAGE);
                        return false;
                    }
                    if (qty <= 0) {
                        JOptionPane.showMessageDialog(host.window(),
                                "Quantity must be a positive integer",
                                "Invalid Quantity",
                                JOptionPane.WARNING_MESSAGE);
                        return false;
                    }
                } catch (NumberFormatException e) {
                    JOptionPane.showMessageDialog(host.window(),
                            "Please enter a valid positive number",
                            "Invalid Quantity",
                            JOptionPane.ERROR_MESSAGE);
                    return false;
                }
                boolean result = super.stopCellEditing();
                if (result) {
                    // Auto-focus search bar after successful edit
                    SwingUtilities.invokeLater(host::focusCodeField);
                }
                return result;
            }
        };
        cardTable.getColumnModel().getColumn(4).setCellEditor(qtyEditor);

        // Set up Unit Price editor with POS-style money entry
        PosMoneyField posField = new PosMoneyField();
        DefaultCellEditor priceEditor = new DefaultCellEditor(posField) {
            @Override
            public Component getTableCellEditorComponent(JTable table, Object value,
                                                         boolean isSelected, int row, int column) {
                // Let DefaultCellEditor set the text via our DocumentFilter, then select all.
                Component editor = super.getTableCellEditorComponent(table, value, isSelected, row, column);
                posField.selectAll();
                return editor;
            }

            @Override
            public Object getCellEditorValue() {
                return String.format(java.util.Locale.ROOT, "$%.2f", posField.getValue());
            }

            @Override
            public boolean stopCellEditing() {
                if (posField.getValue().compareTo(BigDecimal.ZERO) < 0) {
                    JOptionPane.showMessageDialog(host.window(),
                            "Price cannot be negative",
                            "Invalid Price",
                            JOptionPane.WARNING_MESSAGE);
                    return false;
                }
                boolean result = super.stopCellEditing();
                if (result) {
                    SwingUtilities.invokeLater(host::focusCodeField);
                }
                return result;
            }
        };
        cardTable.getColumnModel().getColumn(5).setCellEditor(priceEditor);

        // F1+F2: Register bounty-aware renderer on all non-checkbox columns (cols 1–7)
        BountyAwareRenderer bountyRenderer = new BountyAwareRenderer();
        for (int c = 1; c <= 8; c++) {
            cardTable.getColumnModel().getColumn(c).setCellRenderer(bountyRenderer);
        }
        installRateAndFinishEditors(cardTable, tableModel, host);
        // Finish sits beside Condition; it is the last model column so existing column numbers stay put.
        cardTable.getColumnModel().moveColumn(8, 4);

        // F7: Restore saved column widths from preferences
        restoreColumnWidths(cardTable);

        // F7: Persist column widths whenever the user resizes a column
        cardTable.getColumnModel().addColumnModelListener(new TableColumnModelListener() {
            @Override public void columnMarginChanged(ChangeEvent e) {
                if (cardTable.getTableHeader().getResizingColumn() == null) return;
                Preferences prefs = columnPreferences();
                for (int i = 0; i < cardTable.getColumnCount(); i++) {
                    var column = cardTable.getColumnModel().getColumn(i);
                    prefs.putInt(COLUMN_WIDTH_PREF + column.getModelIndex(), column.getWidth());
                }
            }
            @Override public void columnAdded(TableColumnModelEvent e) {}
            @Override public void columnRemoved(TableColumnModelEvent e) {}
            @Override public void columnMoved(TableColumnModelEvent e) {}
            @Override public void columnSelectionChanged(javax.swing.event.ListSelectionEvent e) {}
        });

        // Add right-click context menu
        JPopupMenu contextMenu = new JPopupMenu();

        JMenuItem deleteItem = new JMenuItem("Delete selected cards");
        deleteItem.addActionListener(e -> host.removeSelected());
        contextMenu.add(deleteItem);

        JMenuItem rateItem = new JMenuItem("Change rate…");
        rateItem.addActionListener(e -> host.changeRate());
        contextMenu.add(rateItem);

        JMenuItem enlargeItem = new JMenuItem("View card image…");
        enlargeItem.addActionListener(e -> {
            int row = cardTable.getSelectedRow();
            if (row >= 0) CardLightbox.show(host.window(),
                    tableModel.items().get(cardTable.convertRowIndexToModel(row)).getCard());
        });
        contextMenu.add(enlargeItem);

        JMenuItem scryfallItem = new JMenuItem("Open in Scryfall");
        scryfallItem.addActionListener(e -> {
            int row = cardTable.getSelectedRow();
            if (row >= 0) {
                int modelRow = cardTable.convertRowIndexToModel(row);
                TradeItem item = tableModel.items().get(modelRow);
                Card card = item.getCard();

                String scryfallUrl = String.format(java.util.Locale.ROOT,
                        "https://scryfall.com/card/%s/%s",
                        card.getSetCode().toLowerCase(),
                        card.getCollectorNumber()
                );

                openInBrowser(scryfallUrl, host);
            }
        });
        contextMenu.add(scryfallItem);

        cardTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() != 2 || !SwingUtilities.isLeftMouseButton(e)) return;
                int viewRow = cardTable.rowAtPoint(e.getPoint()), viewColumn = cardTable.columnAtPoint(e.getPoint());
                if (viewRow < 0 || viewColumn < 0 || cardTable.convertColumnIndexToModel(viewColumn) != 7) return;
                if (!cardTable.isRowSelected(viewRow)) cardTable.setRowSelectionInterval(viewRow, viewRow);
                host.changeRate();
            }

            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                if (e.isPopupTrigger()) {
                    showContextMenu(e);
                }
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                if (e.isPopupTrigger()) {
                    showContextMenu(e);
                }
            }

            private void showContextMenu(java.awt.event.MouseEvent e) {
                int row = cardTable.rowAtPoint(e.getPoint());
                if (row >= 0) {
                    if (!cardTable.isRowSelected(row)) cardTable.setRowSelectionInterval(row, row);
                    contextMenu.show(e.getComponent(), e.getX(), e.getY());
                }
            }
        });

        JScrollPane scrollPane = new JScrollPane(cardTable);
        scrollPane.setBorder(AppTheme.cardBorder(0));
        scrollPane.setColumnHeaderView(cardTable.getTableHeader());
        JPanel tableHeading = AppTheme.transparent(new BorderLayout());
        JLabel itemsHeading = new JLabel("Trade items"); itemsHeading.setFont(AppTheme.FONT_HEADING);
        tableHeading.add(itemsHeading, BorderLayout.WEST);
        add(tableHeading, BorderLayout.NORTH);

        // Add keyboard shortcuts for table
        InputMap inputMap = cardTable.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        ActionMap actionMap = cardTable.getActionMap();

        // + key to duplicate selected card
        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_PLUS, 0), "duplicateCard");
        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, InputEvent.SHIFT_DOWN_MASK), "duplicateCard");
        actionMap.put("duplicateCard", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                host.duplicateSelected();
            }
        });

        // F2 key to open search
        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "openSearch");
        actionMap.put("openSearch", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                host.openSearch();
            }
        });

        add(scrollPane, BorderLayout.CENTER);

        // Button panel with selection controls and remove button
        JPanel buttonPanel = new JPanel(new WrapLayout(FlowLayout.RIGHT, 6, 0));

        JButton selectAllBtn = AppTheme.secondaryButton("Select all");
        selectAllBtn.addActionListener(e -> host.selectAll(true));

        JButton deselectAllBtn = AppTheme.secondaryButton("Deselect all");
        deselectAllBtn.addActionListener(e -> host.selectAll(false));

        JButton removeSelectedBtn = AppTheme.dangerButton("Remove selected");
        removeSelectedBtn.setToolTipText("Remove all highlighted or checked cards");
        removeSelectedBtn.addActionListener(e -> host.removeSelected());

        buttonPanel.add(selectAllBtn);
        buttonPanel.add(deselectAllBtn);
        buttonPanel.add(removeSelectedBtn);

        tableHeading.add(buttonPanel, BorderLayout.EAST);
    }

    public void hideCardImage() { if (imagePopup != null) imagePopup.hide(); }

    public void dispose() { if (imagePopup != null) imagePopup.dispose(); }

    private CardImagePopup imagePopup(Host host) {
        if (imagePopup == null) {
            imagePopup = new CardImagePopup(host.window());
        }
        return imagePopup;
    }

    /** Gives the Finish column a dropdown; the Rate column opens a dialog on double-click. */
    private static void installRateAndFinishEditors(JTable cardTable, TradeTableModel tableModel, Host host) {
        JComboBox<String> finishCombo = new JComboBox<>(new String[]{"Normal", "Foil", "Etched", "Surge Foil"});
        DefaultCellEditor finishEditor = new DefaultCellEditor(finishCombo) {
            private int editingRow = -1;
            @Override public Component getTableCellEditorComponent(JTable table, Object value, boolean selected, int row, int column) {
                editingRow = table.convertRowIndexToModel(row);
                return super.getTableCellEditorComponent(table, value, selected, row, column);
            }
            @Override public boolean stopCellEditing() {
                if (editingRow < 0 || editingRow >= tableModel.getRowCount()) return super.stopCellEditing();
                String code = switch ((String) finishCombo.getSelectedItem()) { case "Foil" -> "F"; case "Etched" -> "E"; case "Surge Foil" -> "S"; default -> ""; };
                // Ask for a price first when the card has none in the new finish, as when adding it.
                if (!code.equals(tableModel.finishAt(editingRow)) && !host.ensureFinishPrice(tableModel.items().get(editingRow), code)) {
                    cancelCellEditing();
                    return true;
                }
                boolean result = super.stopCellEditing();
                if (result) SwingUtilities.invokeLater(host::focusCodeField);
                return result;
            }
        };
        cardTable.getColumnModel().getColumn(8).setCellEditor(finishEditor);
        cardTable.getColumnModel().getColumn(8).setPreferredWidth(90);
    }

    /** Restores only widths saved by manually resizing a column. */
    private static void restoreColumnWidths(JTable cardTable) {
        Preferences prefs = columnPreferences();
        for (int i = 0; i < cardTable.getColumnCount(); i++) {
            int w = prefs.getInt(COLUMN_WIDTH_PREF + cardTable.getColumnModel().getColumn(i).getModelIndex(), -1);
            if (w > 0) cardTable.getColumnModel().getColumn(i).setPreferredWidth(w);
        }
    }

    /** The node of the preferences screen, where widths have always been saved. */
    private static Preferences columnPreferences() {
        return Preferences.userNodeForPackage(PreferencesPanel.class);
    }

    /**
     * Opens a URL in the system's default browser
     */
    private static void openInBrowser(String url, Host host) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new java.net.URI(url));
            } else {
                // Fallback for systems without Desktop support
                String os = System.getProperty("os.name").toLowerCase();
                if (os.contains("win")) {
                    Runtime.getRuntime().exec("rundll32 url.dll,FileProtocolHandler " + url);
                } else if (os.contains("mac")) {
                    Runtime.getRuntime().exec("open " + url);
                } else if (os.contains("nix") || os.contains("nux")) {
                    Runtime.getRuntime().exec("xdg-open " + url);
                }
            }
        } catch (java.io.IOException | java.net.URISyntaxException | RuntimeException e) {
            JOptionPane.showMessageDialog(host.window(),
                    "Could not open browser.\n\nURL: " + url + "\n\nPlease copy and paste this URL into your browser.",
                    "Browser Error",
                    JOptionPane.INFORMATION_MESSAGE);
        }
    }
}
