package com.cardpricer.gui.panel.files;

import com.cardpricer.gui.BackgroundOperation;
import com.cardpricer.model.TradeRecord;
import com.cardpricer.service.ReceiptPrintService;
import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.function.Supplier;

/** Prints, exports and opens the selected trade receipt. */
final class ReceiptActions {

    private final Component owner;
    private final BackgroundOpener opener;
    private final Supplier<BackgroundOperation.Runner> runner;
    private final JLabel status;

    ReceiptActions(Component owner, BackgroundOpener opener, Supplier<BackgroundOperation.Runner> runner, JLabel status) {
        this.owner = owner; this.opener = opener; this.runner = runner; this.status = status;
    }

    void print(TradeRecord r, String content) {
        if (r == null) {
            JOptionPane.showMessageDialog(owner, "Please select a record.", "No Selection", JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            if(content==null) return;
            ReceiptPrintService.printReceipt(content);
        } catch (java.awt.print.PrinterException e) {
            JOptionPane.showMessageDialog(owner, "Print failed: " + e.getMessage(), "Print Error", JOptionPane.ERROR_MESSAGE);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(owner, "Could not read file: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    void saveAsPdf(TradeRecord r, String content) {
        if (r == null) {
            JOptionPane.showMessageDialog(owner, "Please select a record.", "No Selection", JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            if(content==null) return;
            String pdfPath = r.filename.replace(".txt", ".pdf");
            saveReceiptPdf(content, pdfPath);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(owner, "Could not read file: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveReceiptPdf(String content, String outputPath) {
        BackgroundOperation.compute(runner.get(), owner, "Saving PDF", () -> writeAndOpenPdf(content, outputPath),
                Runnable::run, failure -> {});
    }

    /** Runs off the EDT and returns what to show on it afterwards. */
    private Runnable writeAndOpenPdf(String content, String outputPath) {
        try { ReceiptPrintService.saveAsPdf(content, outputPath); }
        catch (Exception e) {
            return () -> JOptionPane.showMessageDialog(owner, "PDF save failed: " + e.getMessage(), "Save error", JOptionPane.ERROR_MESSAGE);
        }
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) Desktop.getDesktop().open(new File(outputPath));
            else return () -> JOptionPane.showMessageDialog(owner, "PDF saved: " + outputPath);
        } catch (Exception e) {
            return () -> JOptionPane.showMessageDialog(owner, "PDF saved: " + outputPath + "\nCould not open the PDF viewer: " + e.getMessage());
        }
        return () -> {};
    }

    void openReceipt(TradeRecord r, String cached) {
        if (r == null) return;
        opener.open("Could not open receipt: ", () -> {
            java.nio.file.Path file = java.nio.file.Path.of(r.filename);
            if (!java.nio.file.Files.isRegularFile(file)) {
                // Older revisions and offline shared receipts live only in the history index.
                if (cached == null) return () -> status.setText("The receipt is still loading");
                file = java.nio.file.Files.createTempFile("receipt-", ".txt");
                java.nio.file.Files.writeString(file, cached);
                file.toFile().deleteOnExit();
            }
            java.nio.file.Path target = file;
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN))
                return () -> status.setText("This computer cannot open files from the app: " + target);
            Desktop.getDesktop().open(target.toFile());
            return () -> {};
        });
    }

    void showFolder(TradeRecord r) {
        if (r == null) {
            JOptionPane.showMessageDialog(owner, "Please select a record.", "No Selection", JOptionPane.WARNING_MESSAGE);
            return;
        }
        File dir = new File(r.filename).getParentFile();
        opener.open("Could not open folder: ", () -> {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(dir);
            }
            return () -> {};
        });
    }
}
