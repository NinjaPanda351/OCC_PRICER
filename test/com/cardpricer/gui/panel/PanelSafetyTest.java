package com.cardpricer.gui.panel;

import com.cardpricer.gui.panel.files.FileDownloads;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JTable;
import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PanelSafetyTest {
    @TempDir Path temp;

    @Test void downloadsReplaceExistingFilesOnlyWhenAsked() throws Exception {
        Path source = Files.writeString(temp.resolve("a.csv"), "new");
        Path other = Files.writeString(temp.resolve("b.csv"), "b");
        Path out = Files.createDirectory(temp.resolve("out"));
        Path existing = Files.writeString(out.resolve("a.csv"), "old");
        var downloads = List.of(new FileDownloads.Download(source, existing),
                new FileDownloads.Download(other, out.resolve("b.csv")));

        assertEquals(new FileDownloads.DownloadResult(1, 1, 0), FileDownloads.copyDownloads(downloads, false));
        assertEquals("old", Files.readString(existing));
        assertEquals(new FileDownloads.DownloadResult(2, 0, 0), FileDownloads.copyDownloads(downloads, true));
        assertEquals("new", Files.readString(existing));
    }

    @Test void fileManagerIsKeptWhileDeleting() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var panel = new FileManagerPanel();
            assertTrue(panel.isSafeToUnload());
            set(panel, "deletionPending", true);
            assertFalse(panel.isSafeToUnload());
        });
    }

    @Test void inventoryCannotBeTypedIntoWhileLoading() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var panel = new InventoryPanel();
            var model = ((JTable) get(panel, "cardTable")).getModel();
            assertTrue(model.isCellEditable(0, 4));
            set(panel, "loading", true);
            for (int column : new int[]{4, 5, 7, 9}) assertFalse(model.isCellEditable(0, column));
            set(panel, "loading", false);
            assertTrue(model.isCellEditable(0, 9));
        });
    }

    private static Object get(Object target, String name) {
        try { var field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static void set(Object target, String name, Object value) {
        try { var field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
}
