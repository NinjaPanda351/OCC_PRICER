package com.cardpricer.gui.panel;

import com.cardpricer.service.AppSettings;
import com.cardpricer.util.AppDataDirectory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/** Drives the File Manager through its components, so it holds however the screen is divided into classes. */
class FileManagerCharacterizationTest {
    @TempDir Path temp;

    @Test void localListFiltersByCategorySortsBySizeAndOffersTheSelectedPath() throws Exception {
        Path folder = AppDataDirectory.combinedFiles().toPath();
        Path small = Files.writeString(folder.resolve("zz-char-small.csv"), "a");
        Path big = Files.writeString(folder.resolve("zz-char-big.csv"), "a".repeat(2048));
        Path ignored = Files.writeString(folder.resolve("zz-char-notes.txt"), "a");
        var panel = create();
        try {
            SwingUtilities.invokeAndWait(() -> combo(panel, "Combined Files").setSelectedItem("Combined Files"));
            JTable table = tables(panel).get(0);
            await(() -> rows(table, "zz-char") == 2);
            SwingUtilities.invokeAndWait(() -> {
                assertNotNull(label(panel, "Found " + table.getRowCount() + " file(s)"));
                table.getRowSorter().setSortKeys(List.of(new RowSorter.SortKey(2, SortOrder.ASCENDING)));
                List<Object> names = column(table, 0).stream().filter(n -> n.toString().startsWith("zz-char")).toList();
                assertEquals(List.of("zz-char-small.csv", "zz-char-big.csv"), names);
                assertTrue(column(table, 2).contains("2.0 KB"));
                JButton copy = buttons(panel, "Copy file path").get(0);
                assertFalse(copy.isEnabled());
                table.setRowSelectionInterval(0, 0);
                assertTrue(copy.isEnabled());
                // Only the latest of two quick refreshes may fill the table.
                combo(panel, "Combined Files").setSelectedItem("Inventory");
                combo(panel, "Combined Files").setSelectedItem("Combined Files");
            });
            await(() -> rows(table, "zz-char") >= 2);
            Thread.sleep(200);
            SwingUtilities.invokeAndWait(() -> assertEquals(2, rows(table, "zz-char")));
        } finally {
            Files.deleteIfExists(small); Files.deleteIfExists(big); Files.deleteIfExists(ignored);
            SwingUtilities.invokeAndWait(panel::removeNotify);
        }
    }

    @Test void sharedTabListsCsvImportsAndKeepsTheScreenWhileOpeningOne() throws Exception {
        Path shared = Files.createDirectory(temp.resolve("shared"));
        Files.writeString(shared.resolve("zz-shared.csv"), "a");
        Files.writeString(shared.resolve("zz-shared.txt"), "a");
        AppSettings.setSharedTradesFolder(shared.toString());
        var panel = create();
        try {
            SwingUtilities.invokeAndWait(() -> tabs(panel).setSelectedIndex(1));
            JTable table = tables(panel).get(1);
            await(() -> table.getRowCount() == 1);
            SwingUtilities.invokeAndWait(() -> {
                assertNotNull(label(panel, "Shared folder: " + shared + "  (1 file(s))"));
                assertEquals("zz-shared.csv", table.getValueAt(0, 0));
                table.setRowSelectionInterval(0, 0);
                assertTrue(panel.isSafeToUnload());
                // Headless tests have no desktop, so opening does nothing, but it still runs in the background.
                assertFalse(Desktop.isDesktopSupported());
                buttons(panel, "Open").get(0).doClick();
                assertFalse(panel.isSafeToUnload());
            });
            await(panel::isSafeToUnload);
        } finally {
            AppSettings.setSharedTradesFolder("");
            SwingUtilities.invokeAndWait(panel::removeNotify);
        }
    }

    @Test void historyShowsReceiptsFindsTextMarksInventoryAndStopsForDeletion() throws Exception {
        Path trades = AppDataDirectory.trades().toPath();
        Path receipt = Files.writeString(trades.resolve("2026-03-04_05-06-07_Zzchar" + System.nanoTime() + ".txt"),
                "Customer Name: Zzchar Person\nPayment Method: Check\nTotal Value: $12.50\nTotal Cards: 2\nMox Opal\nMox Amber\n");
        var panel = create();
        try {
            SwingUtilities.invokeAndWait(() -> {
                panel.showHistory();
                assertEquals(2, tabs(panel).getSelectedIndex());
                textField(panel, "Search trades and receipts").setText("zzchar");
            });
            JTable table = tables(panel).get(2);
            await(() -> table.getRowCount() == 1 && label(panel, "Showing 1 of 1 trades") != null);
            JTextArea preview = all(panel, JTextArea.class, a -> !a.isEditable()).get(0);
            SwingUtilities.invokeAndWait(() -> {
                assertNotNull(label(panel, "Trades: 1"));
                assertNotNull(label(panel, "  Cards: 2"));
                assertNotNull(label(panel, "  Total: $12.50"));
                assertFalse(buttons(panel, "Delete trade").get(0).isEnabled());
                table.setRowSelectionInterval(0, 0);
            });
            await(() -> preview.getText().contains("Mox Opal"));
            SwingUtilities.invokeAndWait(() -> {
                for (String text : List.of("Delete trade", "Print", "Save as PDF", "Open receipt", "Copy import name", "Edit trade"))
                    assertTrue(buttons(panel, text).get(0).isEnabled(), text);
                assertFalse(buttons(panel, "Revision history").get(0).isEnabled());
                textField(panel, "Find in this receipt").setText("mox");
                assertNotNull(label(panel, "1 of 2"));
                assertEquals(2, preview.getHighlighter().getHighlights().length);
                buttons(panel, "▼").get(0).doClick();
                assertNotNull(label(panel, "2 of 2"));
                buttons(panel, "▼").get(0).doClick();
                assertNotNull(label(panel, "1 of 2"));
                buttons(panel, "▲").get(0).doClick();
                assertNotNull(label(panel, "2 of 2"));
                textField(panel, "Find in this receipt").setText("absent");
                assertNotNull(label(panel, "No matches"));
                all(panel, JCheckBox.class, box -> "Inventoried into POS".equals(box.getText())).get(0).doClick();
            });
            // The label changes only after the status was saved, and the table must then show it.
            await(() -> label(panel, "POS status: saved locally; syncing...") != null);
            await(() -> all(panel, javax.swing.JTable.class, grid -> grid.getColumnCount() == 6
                    && "In POS".equals(grid.getColumnName(5))
                    && Boolean.TRUE.equals(grid.getValueAt(0, 5))).size() == 1);
            SwingUtilities.invokeAndWait(() ->
                    assertTrue(all(panel, JCheckBox.class, box -> true).get(0).isSelected()));
            SwingUtilities.invokeAndWait(() -> {
                invoke(panel, "beginDeletion");
                assertFalse(panel.isSafeToUnload());
                assertNotNull(label(panel, "Deleting..."));
                assertFalse(buttons(panel, "Delete trade").get(0).isEnabled());
                assertFalse(buttons(panel, "Print").get(0).isEnabled());
            });
        } finally {
            SwingUtilities.invokeAndWait(panel::removeNotify);
            Files.deleteIfExists(receipt);
        }
    }

    private static FileManagerPanel create() throws Exception {
        var holder = new AtomicReference<FileManagerPanel>();
        SwingUtilities.invokeAndWait(() -> holder.set(new FileManagerPanel()));
        return holder.get();
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        var ready = new AtomicBoolean();
        while (System.nanoTime() < deadline) {
            SwingUtilities.invokeAndWait(() -> ready.set(condition.getAsBoolean()));
            if (ready.get()) return;
            Thread.sleep(10);
        }
        fail("Background work did not finish");
    }

    private static <T extends Component> List<T> all(Container root, Class<T> type, Predicate<T> wanted) {
        var found = new ArrayList<T>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child) && wanted.test(type.cast(child))) found.add(type.cast(child));
            if (child instanceof Container nested) found.addAll(all(nested, type, wanted));
        }
        return found;
    }

    private static JTabbedPane tabs(Container root) { return all(root, JTabbedPane.class, t -> true).get(0); }

    /** Local, shared and history tables, in tab order. */
    private static List<JTable> tables(Container root) {
        JTabbedPane tabs = tabs(root);
        var found = new ArrayList<JTable>();
        for (int i = 0; i < tabs.getTabCount(); i++)
            found.add(all((Container) tabs.getComponentAt(i), JTable.class, t -> true).get(0));
        return found;
    }

    private static List<JButton> buttons(Container root, String text) {
        return all(root, JButton.class, b -> text.equals(b.getText()));
    }

    private static JLabel label(Container root, String text) {
        return all(root, JLabel.class, l -> text.equals(l.getText())).stream().findFirst().orElse(null);
    }

    private static JTextField textField(Container root, String placeholder) {
        return all(root, JTextField.class, f -> placeholder.equals(f.getClientProperty("JTextField.placeholderText"))).get(0);
    }

    @SuppressWarnings("unchecked")
    private static JComboBox<String> combo(Container root, String item) {
        return all(root, JComboBox.class, c -> ((DefaultComboBoxModel<?>) c.getModel()).getIndexOf(item) >= 0).get(0);
    }

    private static List<Object> column(JTable table, int column) {
        var values = new ArrayList<>();
        for (int row = 0; row < table.getRowCount(); row++) values.add(table.getValueAt(row, column));
        return values;
    }

    private static long rows(JTable table, String prefix) {
        return column(table, 0).stream().filter(v -> v.toString().startsWith(prefix)).count();
    }

    private static void invoke(Object target, String name) {
        try { var method = target.getClass().getDeclaredMethod(name); method.setAccessible(true); method.invoke(target); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
}
