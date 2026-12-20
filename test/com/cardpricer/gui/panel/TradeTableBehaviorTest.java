package com.cardpricer.gui.panel;

import com.cardpricer.model.Card;
import com.cardpricer.model.TradeItem;
import com.cardpricer.service.TradeSessionService;
import com.cardpricer.util.PosMoneyField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import javax.swing.table.TableColumn;
import java.awt.HeadlessException;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.util.List;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.*;

/** Trade table editing, sorting, column widths and bindings. A warning dialog shows up here as a HeadlessException. */
class TradeTableBehaviorTest {
    private static final String WIDTH_KEY = "trade.table.manual.col.";
    private static final Preferences PREFS = Preferences.userNodeForPackage(PreferencesPanel.class);

    private TradePanel panel;
    private JTable table;

    @BeforeEach void open() throws Exception {
        clearWidths();
        SwingUtilities.invokeAndWait(this::create);
    }

    @AfterEach void close() throws Exception {
        SwingUtilities.invokeAndWait(this::destroy);
        clearWidths();
    }

    @Test void quantityEditsAreValidated() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            add("1", "1.00");
            for (String bad : new String[]{"0", "-2", "10000", "abc", ""}) {
                JTextField field = edit(0, 4);
                field.setText(bad);
                assertThrows(HeadlessException.class, () -> table.getCellEditor().stopCellEditing(), bad);
                assertTrue(table.isEditing(), bad);
                assertEquals(1, value(0, 4), bad);
                table.getCellEditor().cancelCellEditing();
            }
            edit(0, 4).setText(" 9999 ");
            assertTrue(table.getCellEditor().stopCellEditing());
            assertEquals(9999, value(0, 4));
            item(0).setQuantity(20_000); // a saved line over the limit may be left as it is
            edit(0, 4);
            assertTrue(table.getCellEditor().stopCellEditing());
            assertEquals(20_000, value(0, 4));
        });
    }

    @Test void priceEditsAreTypedAsMoneyAndNegativesAreRefused() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            add("1", "4.00");
            PosMoneyField field = (PosMoneyField) edit(0, 5);
            assertEquals("4.00", field.getSelectedText());
            field.replaceSelection("-1250");
            assertTrue(table.getCellEditor().stopCellEditing());
            assertEquals("$12.50", value(0, 5));

            field = (PosMoneyField) edit(0, 5);
            field.setValue(new BigDecimal("-1"));
            assertThrows(HeadlessException.class, () -> table.getCellEditor().stopCellEditing());
            assertTrue(table.isEditing());
            assertEquals("$12.50", value(0, 5));
            table.getCellEditor().cancelCellEditing();
        });
    }

    @Test void finishEditorAsksForAMissingPriceAndRateOpensADialog() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            add("1", "4.00");
            panel.priceAsker = (card, finish) -> null;
            choose(8, "Foil");
            assertFalse(table.isEditing());
            assertEquals("Normal", value(0, 8));

            panel.priceAsker = (card, finish) -> BigDecimal.ZERO;
            assertThrows(HeadlessException.class, () -> choose(8, "Foil"));
            if (table.isEditing()) table.getCellEditor().cancelCellEditing();
            assertEquals("Normal", value(0, 8));

            panel.priceAsker = (card, finish) -> new BigDecimal("9.00");
            choose(8, "Foil");
            assertEquals("Foil", value(0, 8));
            assertEquals("$9.00", value(0, 5));
            choose(3, "LP");
            assertEquals("LP", value(0, 3));

            assertFalse(table.getModel().isCellEditable(0, 7));
            assertThrows(HeadlessException.class, () -> mouse(MouseEvent.MOUSE_CLICKED, 0, 7, 2));
            assertArrayEquals(new int[]{0}, table.getSelectedRows());
            assertDoesNotThrow(() -> mouse(MouseEvent.MOUSE_CLICKED, 0, 7, 1));
        });
    }

    @Test void sortingCyclesBackToTheOrderCardsWereAdded() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            add("11", "10.00");
            add("2", "9.00");
            add("100", "20.00");
            var sorter = table.getRowSorter();
            for (int column : new int[]{1, 5, 6}) {
                sorter.toggleSortOrder(column);
                assertEquals(column == 1 ? List.of("2", "11", "100") : List.of("2", "11", "100"), numbers());
                sorter.toggleSortOrder(column);
                assertEquals(List.of("100", "11", "2"), numbers());
                sorter.toggleSortOrder(column);
                assertTrue(sorter.getSortKeys().isEmpty());
                assertEquals(List.of("11", "2", "100"), numbers());
            }
            sorter.toggleSortOrder(7);
            assertTrue(sorter.getSortKeys().isEmpty());
        });
    }

    @Test void onlyColumnsResizedByHandAreRememberedAndRestored() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(List.of(0, 1, 2, 3, 8, 4, 5, 6, 7), order());
            int[] widths = {40, 120, 280, 80, 60, 100, 100, 110, 90};
            for (int i = 0; i < widths.length; i++) assertEquals(widths[i], column(i).getPreferredWidth(), "column " + i);

            column(2).setWidth(333);
            assertEquals(-1, PREFS.getInt(WIDTH_KEY + 2, -1));
            table.getTableHeader().setResizingColumn(column(2));
            column(2).setWidth(345);
            table.getTableHeader().setResizingColumn(null);
            for (int i = 0; i < widths.length; i++)
                assertEquals(column(i).getWidth(), PREFS.getInt(WIDTH_KEY + i, -1), "column " + i);
            assertEquals(345, PREFS.getInt(WIDTH_KEY + 2, -1));
            PREFS.putInt(WIDTH_KEY + 8, 123);

            destroy();
            create();
            assertEquals(345, column(2).getPreferredWidth());
            assertEquals(123, column(8).getPreferredWidth());
        });
    }

    @Test void tableKeysAreBoundAndCardArtIsOnlyForTheNameColumn() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            add("1", "4.00");
            var keys = table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
            assertEquals("duplicateCard", keys.get(KeyStroke.getKeyStroke(KeyEvent.VK_PLUS, 0)));
            assertEquals("duplicateCard", keys.get(KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, InputEvent.SHIFT_DOWN_MASK)));
            assertEquals("openSearch", keys.get(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0)));
            table.setRowSelectionInterval(0, 0);
            table.getActionMap().get("duplicateCard").actionPerformed(new ActionEvent(table, 0, ""));
            assertEquals(2, table.getRowCount());
            assertArrayEquals(new int[]{1}, table.getSelectedRows());

            item(0).getCard().setImageUrl("https://example.invalid/card.jpg");
            assertDoesNotThrow(() -> mouse(MouseEvent.MOUSE_MOVED, 0, 1, 0));
            assertThrows(HeadlessException.class, () -> mouse(MouseEvent.MOUSE_MOVED, 0, 2, 0));
        });
    }

    private void create() {
        panel = new TradePanel();
        invoke("clearTradeState");
        table = (JTable) field("cardTable");
    }

    private void destroy() {
        if (table.isEditing()) table.getCellEditor().cancelCellEditing();
        invoke("clearTradeState");
        panel.disposeResources();
        TradeSessionService.clearAutosave();
    }

    private static void clearWidths() {
        for (int i = 0; i < 9; i++) PREFS.remove(WIDTH_KEY + i);
    }

    private void add(String number, String price) {
        Card card = new Card("Card " + number, "TST", number);
        card.setRarity("rare");
        card.setPrice(price);
        assertTrue(panel.addFetchedCard(card, "", "TST"));
    }

    private Object value(int row, int modelColumn) { return table.getModel().getValueAt(row, modelColumn); }

    @SuppressWarnings("unchecked")
    private TradeItem item(int row) { return ((List<TradeItem>) field("receivedCards")).get(row); }

    private JTextField edit(int row, int modelColumn) {
        assertTrue(table.editCellAt(row, table.convertColumnIndexToView(modelColumn)));
        return (JTextField) table.getEditorComponent();
    }

    private void choose(int modelColumn, String item) {
        assertTrue(table.editCellAt(0, table.convertColumnIndexToView(modelColumn)));
        ((JComboBox<?>) table.getEditorComponent()).setSelectedItem(item);
    }

    private List<String> numbers() {
        return java.util.stream.IntStream.range(0, table.getRowCount())
                .mapToObj(i -> item(table.convertRowIndexToModel(i)).getCard().getCollectorNumber()).toList();
    }

    private TableColumn column(int modelColumn) {
        return table.getColumnModel().getColumn(table.convertColumnIndexToView(modelColumn));
    }

    private List<Integer> order() {
        return java.util.Collections.list(table.getColumnModel().getColumns()).stream().map(TableColumn::getModelIndex).toList();
    }

    private void mouse(int type, int row, int modelColumn, int clicks) {
        table.setSize(table.getPreferredSize());
        table.doLayout();
        Rectangle cell = table.getCellRect(row, table.convertColumnIndexToView(modelColumn), false);
        var event = new MouseEvent(table, type, 0, 0, (int) cell.getCenterX(), (int) cell.getCenterY(), clicks, false,
                clicks == 0 ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1);
        if (type == MouseEvent.MOUSE_MOVED) {
            for (var listener : table.getMouseMotionListeners())
                if (listener.getClass().getName().startsWith("com.cardpricer")) listener.mouseMoved(event);
        } else {
            for (var listener : table.getMouseListeners())
                if (listener.getClass().getName().startsWith("com.cardpricer")) listener.mouseClicked(event);
        }
    }

    private Object field(String name) {
        try { var f = TradePanel.class.getDeclaredField(name); f.setAccessible(true); return f.get(panel); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private void invoke(String name) {
        try { var m = TradePanel.class.getDeclaredMethod(name); m.setAccessible(true); m.invoke(panel); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
}
