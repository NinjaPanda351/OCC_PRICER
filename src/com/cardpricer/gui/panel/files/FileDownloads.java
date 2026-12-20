package com.cardpricer.gui.panel.files;

import com.cardpricer.gui.BackgroundOperation;
import javax.swing.*;
import java.awt.Component;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/** Copies selected files to a folder the user chose, asking before replacing anything. */
public final class FileDownloads {

    // Keeps the logger name these messages had before the code moved out of the panel.
    private static final System.Logger LOG = System.getLogger("com.cardpricer.gui.panel.FileManagerPanel");

    private final Supplier<Component> owner;
    private final Supplier<BackgroundOperation.Runner> runner;
    private final IntConsumer downloaded;

    /** {@code downloaded} is told how many files were copied, after the user has seen the summary. */
    public FileDownloads(Supplier<Component> owner, Supplier<BackgroundOperation.Runner> runner, IntConsumer downloaded) {
        this.owner = owner; this.runner = runner; this.downloaded = downloaded;
    }

    /** Checks for existing targets and copies off the EDT, asking about existing files in between. */
    public void downloadTo(List<Download> downloads, File destinationDir) {
        BackgroundOperation.compute(runner.get(), owner.get(), "Checking download location",
                () -> downloads.stream().filter(d -> Files.exists(d.target())).count(),
                existing -> confirmAndCopy(downloads, destinationDir, existing), failure -> {});
    }

    private void confirmAndCopy(List<Download> downloads, File destinationDir, long existing) {
        boolean overwrite = false;
        if (existing > 0) {
            String[] options = {"Overwrite", "Skip existing", "Cancel"};
            int choice = JOptionPane.showOptionDialog(owner.get(),
                    existing + " of the selected file(s) already exist in " + destinationDir.getAbsolutePath() + ".",
                    "Files already exist", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                    null, options, options[1]);
            if (choice != 0 && choice != 1) return;
            overwrite = choice == 0;
        }
        boolean replace = overwrite;
        BackgroundOperation.compute(runner.get(), owner.get(), "Downloading files",
                () -> copyDownloads(downloads, replace), copied -> reportDownload(copied, destinationDir), failure -> {});
    }

    private void reportDownload(DownloadResult copied, File destinationDir) {
        int successCount = copied.copied();

        String message = "Download complete!\n\n" +
                "Success: " + successCount + " file(s)\n" +
                "Skipped (already there): " + copied.skipped() + " file(s)\n" +
                "Failed: " + copied.failed() + " file(s)\n\n" +
                "Location: " + destinationDir.getAbsolutePath();

        JOptionPane.showMessageDialog(owner.get(),
                message,
                "Download Complete",
                JOptionPane.INFORMATION_MESSAGE);

        downloaded.accept(successCount);
    }

    public record Download(Path source, Path target) {}
    public record DownloadResult(int copied, int skipped, int failed) {}

    /** Copies each file; an existing target is replaced only when {@code overwrite} is set. */
    public static DownloadResult copyDownloads(List<Download> downloads, boolean overwrite) {
        int copied = 0, skipped = 0, failed = 0;
        for (Download download : downloads) {
            try {
                if (overwrite) Files.copy(download.source(), download.target(), StandardCopyOption.REPLACE_EXISTING);
                else Files.copy(download.source(), download.target());
                copied++;
            } catch (java.nio.file.FileAlreadyExistsException e) {
                skipped++;
            } catch (IOException e) {
                failed++;
                // NIO messages carry file paths, and trade file names can hold customer names.
                IOException redacted = new IOException(e.getClass().getName());
                redacted.setStackTrace(e.getStackTrace());
                LOG.log(System.Logger.Level.WARNING, "File download copy failed", redacted);
            }
        }
        return new DownloadResult(copied, skipped, failed);
    }
}
