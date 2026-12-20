package com.cardpricer.gui.panel.files;

import javax.swing.*;
import java.awt.Component;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** "Copy file path" button for a table whose rows each name a CSV import. */
final class CopyPathButton {
    private CopyPathButton() {}

    static JButton create(Component owner, JTable table, java.util.function.IntFunction<String> pathAtRow,
                          JLabel feedback) {
        JButton button = new JButton("Copy file path");
        button.setToolTipText("Copy the full CSV import path; multiple selected paths are copied on separate lines.");
        button.setEnabled(table.getSelectedRowCount() > 0);
        table.getSelectionModel().addListSelectionListener(e ->
                button.setEnabled(table.getSelectedRowCount() > 0));
        button.addActionListener(e -> {
            int[] selectedRows = table.getSelectedRows();
            if (selectedRows.length == 0) return;
            List<Path> paths = new ArrayList<>();
            for (int row : selectedRows) {
                String path = pathAtRow.apply(table.convertRowIndexToModel(row));
                paths.add(Path.of(path).toAbsolutePath().normalize());
            }
            button.setEnabled(false);
            feedback.setText("Checking CSV files...");
            // Shared paths can be slow. Check availability off the EDT before copying.
            new SwingWorker<Boolean, Void>() {
                @Override protected Boolean doInBackground() {
                    return paths.stream().allMatch(Files::isRegularFile);
                }
                @Override protected void done() {
                    try {
                        if (!get()) {
                            feedback.setText("CSV import file unavailable. Refresh or retry the trade export.");
                            return;
                        }
                        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(
                                String.join(System.lineSeparator(), paths.stream().map(Path::toString).toList())), null);
                        feedback.setText(paths.size() == 1 ? "CSV file path copied" : paths.size() + " CSV file paths copied");
                    } catch (Exception ex) {
                        JOptionPane.showMessageDialog(owner, "Could not copy the CSV file path. Please try again.",
                                "Copy unavailable", JOptionPane.ERROR_MESSAGE);
                    } finally { button.setEnabled(table.getSelectedRowCount() > 0); }
                }
            }.execute();
        });
        return button;
    }
}
