package com.cardpricer.gui.panel;

import com.cardpricer.gui.panel.files.FileDownloads;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** The handlers must hand file work to the background runner instead of doing it on the EDT. */
class BackgroundFileWorkTest {
    @TempDir Path temp;

    private record Job(Runnable operation, Runnable completed) {}
    private final ArrayDeque<Job> jobs = new ArrayDeque<>();

    /** Runs the next captured operation on this thread (not the EDT) and its completion on the EDT. */
    private void finishNext() throws Exception {
        Job job = jobs.remove();
        job.operation().run();
        SwingUtilities.invokeAndWait(job.completed());
    }

    @Test void downloadsAreCheckedAndCopiedByTheBackgroundRunner() throws Exception {
        Path source = Files.writeString(temp.resolve("a.csv"), "new");
        Path out = Files.createDirectory(temp.resolve("out"));
        Path target = out.resolve("a.csv");
        SwingUtilities.invokeAndWait(() -> {
            var panel = new FileManagerPanel();
            panel.background = (owner, title, operation, completed) -> jobs.add(new Job(operation, completed));
            panel.downloadTo(List.of(new FileDownloads.Download(source, target)), out.toFile());
        });
        assertEquals(1, jobs.size());
        finishNext();
        assertFalse(Files.exists(target), "Copying must wait for the background runner");
        jobs.remove().operation().run();
        assertEquals("new", Files.readString(target));
    }

    @Test void bountyFilesAreReadAndWrittenByTheBackgroundRunner() throws Exception {
        File file = temp.resolve("bounties.csv").toFile();
        var holder = new AtomicReference<PreferencesPanel>();
        var rows = new ArrayList<DefaultTableModel>();
        SwingUtilities.invokeAndWait(() -> {
            var panel = new PreferencesPanel();
            holder.set(panel);
            panel.background = (owner, title, operation, completed) -> jobs.add(new Job(operation, completed));
            var model = (DefaultTableModel) get(bounties(panel), "bountyTableModel");
            rows.add(model);
            model.setRowCount(0);
            model.addRow(new String[]{"Black Lotus", "80", "60"});
            panel.exportBountiesCsv(file);
            // The snapshot was taken on the EDT, so later edits do not change the export.
            model.setValueAt("Changed", 0, 0);
        });
        assertFalse(file.exists(), "Writing must wait for the background runner");
        finishNext();
        assertTrue(Files.readString(file.toPath()).contains("Black Lotus,80,60"));
        SwingUtilities.invokeAndWait(() -> assertEquals("Exported to bounties.csv",
                ((JLabel) get(bounties(holder.get()), "bountiesStatusLabel")).getText()));

        SwingUtilities.invokeAndWait(() -> holder.get().importBountyCsv(file));
        assertEquals(1, jobs.size(), "Parsing must wait for the background runner");
        assertEquals("Changed", rows.getFirst().getValueAt(0, 0));
    }

    private static Object bounties(PreferencesPanel panel) { return get(get(panel, "buyRates"), "bounties"); }

    private static Object get(Object target, String name) {
        try { var field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
}
