package com.cardpricer.gui.panel.preferences;

import com.cardpricer.gui.BackgroundOperation;
import com.cardpricer.model.BountyCard;
import com.cardpricer.pricing.BuyRateService;
import com.cardpricer.util.AppTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** The bounty card table on the Buy Rates tab, with CSV import and export. */
final class BountySection {

    private final Component owner;
    private final BuyRateService buyRateService;
    private final BackgroundOperation.Runner background;
    private final Runnable reviewSharedRates;
    private final Runnable updateRatesSyncStatus;
    private DefaultTableModel bountyTableModel;
    private JTable bountyTable;
    private JLabel bountiesStatusLabel;

    BountySection(Component owner, BuyRateService buyRateService, BackgroundOperation.Runner background,
                  Runnable reviewSharedRates, Runnable updateRatesSyncStatus) {
        this.owner = owner;
        this.buyRateService = buyRateService;
        this.background = background;
        this.reviewSharedRates = reviewSharedRates;
        this.updateRatesSyncStatus = updateRatesSyncStatus;
    }

    void showStatus(String text) {
        bountiesStatusLabel.setText(text);
    }

    JPanel create() {
        JPanel bountySection = new JPanel(new BorderLayout(8, 8));
        bountySection.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("Bounty Cards"),
                new EmptyBorder(10, 10, 10, 10)
        ));

        bountyTableModel = new DefaultTableModel(
                new String[]{"Card Name", "Credit (%)", "Check (%)"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return true; }
        };
        bountyTable = new JTable(bountyTableModel);
        bountyTable.setRowHeight(24);
        bountyTable.getTableHeader().setReorderingAllowed(false);

        // '+' key duplicates the selected row
        bountyTable.getInputMap(JComponent.WHEN_FOCUSED).put(
                KeyStroke.getKeyStroke('+'), "duplicateRow");
        bountyTable.getActionMap().put("duplicateRow", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) {
                int row = bountyTable.getSelectedRow();
                if (row < 0) return;
                // Stop any active cell editor first
                if (bountyTable.isEditing()) bountyTable.getCellEditor().stopCellEditing();
                String name   = (String) bountyTableModel.getValueAt(row, 0);
                String credit = (String) bountyTableModel.getValueAt(row, 1);
                String check  = (String) bountyTableModel.getValueAt(row, 2);
                bountyTableModel.addRow(new String[]{name, credit, check});
                int newRow = bountyTableModel.getRowCount() - 1;
                bountyTable.setRowSelectionInterval(newRow, newRow);
                bountyTable.scrollRectToVisible(bountyTable.getCellRect(newRow, 0, true));
                bountiesStatusLabel.setText("Row duplicated — click Save Bounties to persist.");
                bountiesStatusLabel.setForeground(UIManager.getColor("Label.foreground"));
            }
        });
        JScrollPane bountyScroll = new com.cardpricer.gui.ResponsiveTableScroll(bountyTable, 220, 110, 110);
        bountyScroll.setPreferredSize(new Dimension(500, 140));
        bountySection.add(bountyScroll, BorderLayout.CENTER);

        JPanel bountyBtns = new JPanel(new com.cardpricer.gui.WrapLayout(FlowLayout.LEFT, 8, 0));
        JButton addBountyBtn    = new JButton("Add Bounty");
        JButton removeBountyBtn = AppTheme.dangerButton("Remove Selected");
        JButton importCsvBtn    = new JButton("Import CSV");
        JButton exportCsvBtn    = new JButton("Export CSV");
        JButton saveBountiesBtn = AppTheme.primaryButton("Save Bounties");

        bountiesStatusLabel = new JLabel(" ");
        bountiesStatusLabel.setFont(bountiesStatusLabel.getFont().deriveFont(Font.ITALIC, 11f));

        addBountyBtn.addActionListener(e -> showAddBountyDialog());
        removeBountyBtn.addActionListener(e -> {
            int row = bountyTable.getSelectedRow();
            if (row >= 0) {
                bountyTableModel.removeRow(row);
                bountiesStatusLabel.setText("Row removed — click Save Bounties to persist.");
                bountiesStatusLabel.setForeground(UIManager.getColor("Label.foreground"));
            }
        });
        importCsvBtn.addActionListener(e -> importBountyCsv());
        exportCsvBtn.addActionListener(e -> exportBountiesCsv());
        saveBountiesBtn.addActionListener(e -> saveBounties());

        bountyBtns.add(addBountyBtn);
        bountyBtns.add(removeBountyBtn);
        bountyBtns.add(importCsvBtn);
        bountyBtns.add(exportCsvBtn);
        bountyBtns.add(saveBountiesBtn);
        JButton reviewBountiesBtn=new JButton("Review shared rates…");
        reviewBountiesBtn.addActionListener(e -> reviewSharedRates.run());
        bountyBtns.add(reviewBountiesBtn);
        bountyBtns.add(bountiesStatusLabel);
        bountySection.add(bountyBtns, BorderLayout.SOUTH);

        JLabel bountyHelp = new JLabel(
                "<html>Bounty cards override tier rules for <b>any printing</b> of the named card (case-insensitive).<br>"
                + "CSV import format: <code>CARD NAME,CREDIT PERCENT,CHECK PERCENT</code></html>");
        bountyHelp.setFont(bountyHelp.getFont().deriveFont(Font.ITALIC, 11f));
        bountyHelp.setForeground(UIManager.getColor("Label.disabledForeground"));
        bountySection.add(bountyHelp, BorderLayout.NORTH);

        bountySection.setAlignmentX(Component.LEFT_ALIGNMENT);
        bountySection.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        return bountySection;
    }

    /** Populates the bounty table from the current BuyRateService state. */
    void load() {
        if (bountyTableModel == null) return;
        bountyTableModel.setRowCount(0);
        for (BountyCard b : buyRateService.getBounties()) {
            String creditStr = b.creditRate.multiply(new BigDecimal("100"))
                                    .stripTrailingZeros().toPlainString();
            String checkStr  = b.checkRate.multiply(new BigDecimal("100"))
                                    .stripTrailingZeros().toPlainString();
            bountyTableModel.addRow(new String[]{b.cardName, creditStr, checkStr});
        }
    }

    /** Opens a dialog to add a single bounty card entry. */
    private void showAddBountyDialog() {
        JTextField nameField   = new JTextField(20);
        JTextField creditField = new JTextField("75", 6);
        JTextField checkField  = new JTextField("50", 6);

        JPanel dialogPanel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets  = new Insets(4, 4, 4, 4);
        gbc.anchor  = GridBagConstraints.WEST;
        gbc.fill    = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        dialogPanel.add(new JLabel("Card Name:"), gbc);
        gbc.gridx = 1; gbc.weightx = 1.0;
        dialogPanel.add(nameField, gbc);

        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0;
        dialogPanel.add(new JLabel("Credit %:"), gbc);
        gbc.gridx = 1; gbc.weightx = 1.0;
        dialogPanel.add(creditField, gbc);

        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0;
        dialogPanel.add(new JLabel("Check %:"), gbc);
        gbc.gridx = 1; gbc.weightx = 1.0;
        dialogPanel.add(checkField, gbc);

        int result = JOptionPane.showConfirmDialog(owner, dialogPanel,
                "Add Bounty Card", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (result != JOptionPane.OK_OPTION) return;

        String name = nameField.getText().trim();
        if (name.isEmpty()) {
            JOptionPane.showMessageDialog(owner, "Card name cannot be empty.",
                    "Invalid Input", JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            new BigDecimal(creditField.getText().trim());
            new BigDecimal(checkField.getText().trim());
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(owner, "Credit and Check must be valid numbers.",
                    "Invalid Input", JOptionPane.WARNING_MESSAGE);
            return;
        }

        // F4: Check for duplicate name (case-insensitive)
        int existingRow = -1;
        for (int r = 0; r < bountyTableModel.getRowCount(); r++) {
            String existing = ((String) bountyTableModel.getValueAt(r, 0)).trim();
            if (existing.equalsIgnoreCase(name)) {
                existingRow = r;
                break;
            }
        }
        if (existingRow >= 0) {
            int overwrite = JOptionPane.showConfirmDialog(owner,
                    "A bounty for \"" + name + "\" already exists.\nOverwrite it?",
                    "Duplicate Bounty",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            if (overwrite == JOptionPane.YES_OPTION) {
                bountyTableModel.setValueAt(name,                      existingRow, 0);
                bountyTableModel.setValueAt(creditField.getText().trim(), existingRow, 1);
                bountyTableModel.setValueAt(checkField.getText().trim(),  existingRow, 2);
                bountyTable.setRowSelectionInterval(existingRow, existingRow);
                bountyTable.scrollRectToVisible(bountyTable.getCellRect(existingRow, 0, true));
                bountiesStatusLabel.setText("Row updated — click Save Bounties to persist.");
                bountiesStatusLabel.setForeground(UIManager.getColor("Label.foreground"));
            }
            return;
        }

        bountyTableModel.addRow(new String[]{name, creditField.getText().trim(), checkField.getText().trim()});
        int newRow = bountyTableModel.getRowCount() - 1;
        bountyTable.setRowSelectionInterval(newRow, newRow);
        bountyTable.scrollRectToVisible(bountyTable.getCellRect(newRow, 0, true));
        bountiesStatusLabel.setText("Row added — click Save Bounties to persist.");
        bountiesStatusLabel.setForeground(UIManager.getColor("Label.foreground"));
    }

    /** Opens a CSV file chooser, parses the file, then merges or replaces the bounty table. */
    private void importBountyCsv() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Import Bounty CSV");
        chooser.setFileFilter(new FileNameExtensionFilter("CSV / Text files (*.csv, *.txt)", "csv", "txt"));
        if (chooser.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION) return;

        importBountyCsv(chooser.getSelectedFile());
    }

    /** Parses off the EDT, then asks how to import the rows. */
    void importBountyCsv(File file) {
        com.cardpricer.gui.BackgroundOperation.compute(background, owner, "Reading bounty CSV",
                () -> buyRateService.parseBountyCsv(file), this::importBounties,
                ex -> JOptionPane.showMessageDialog(owner,
                        "Failed to parse CSV:\n" + ex.getMessage(),
                        "Import Error", JOptionPane.ERROR_MESSAGE));
    }

    private void importBounties(List<BountyCard> parsed) {
        if (parsed.isEmpty()) {
            JOptionPane.showMessageDialog(owner, "No valid bounty rows found in the file.",
                    "Import", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        // Ask user: Add (merge) or Replace
        String[] options = {"Import and Add", "Import and Replace", "Cancel"};
        int choice = JOptionPane.showOptionDialog(owner,
                "Found " + parsed.size() + " bounty row(s) in the file.\n"
                + "How should they be imported?",
                "Import Mode",
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                null, options, options[0]);

        if (choice == 2 || choice == JOptionPane.CLOSED_OPTION) return;

        if (choice == 1) {
            // Import and Replace — clear table first
            bountyTableModel.setRowCount(0);
        }

        // Merge: build a name→row map of existing entries so incoming overwrites duplicates
        if (choice == 0) {
            // Build index of existing rows by name (upper-cased)
            java.util.Map<String, Integer> existingIndex = new java.util.HashMap<>();
            for (int r = 0; r < bountyTableModel.getRowCount(); r++) {
                String existing = ((String) bountyTableModel.getValueAt(r, 0)).toUpperCase();
                existingIndex.put(existing, r);
            }
            for (BountyCard b : parsed) {
                String creditStr = b.creditRate.multiply(new BigDecimal("100"))
                                        .stripTrailingZeros().toPlainString();
                String checkStr  = b.checkRate.multiply(new BigDecimal("100"))
                                        .stripTrailingZeros().toPlainString();
                Integer existRow = existingIndex.get(b.cardName.toUpperCase());
                if (existRow != null) {
                    bountyTableModel.setValueAt(b.cardName, existRow, 0);
                    bountyTableModel.setValueAt(creditStr,  existRow, 1);
                    bountyTableModel.setValueAt(checkStr,   existRow, 2);
                } else {
                    bountyTableModel.addRow(new String[]{b.cardName, creditStr, checkStr});
                }
            }
        } else {
            // Replace — table already cleared, just add all
            for (BountyCard b : parsed) {
                String creditStr = b.creditRate.multiply(new BigDecimal("100"))
                                        .stripTrailingZeros().toPlainString();
                String checkStr  = b.checkRate.multiply(new BigDecimal("100"))
                                        .stripTrailingZeros().toPlainString();
                bountyTableModel.addRow(new String[]{b.cardName, creditStr, checkStr});
            }
        }

        bountiesStatusLabel.setText("Imported " + parsed.size() + " row(s) — click Save Bounties to persist.");
        bountiesStatusLabel.setForeground(UIManager.getColor("Label.foreground"));
    }

    /** Reads the bounty table rows and persists them via BuyRateService. */
    private void saveBounties() {
        if (bountyTable.isEditing() && !bountyTable.getCellEditor().stopCellEditing()) return;
        List<BountyCard> newBounties = new ArrayList<>();
        for (int i = 0; i < bountyTableModel.getRowCount(); i++) {
            try {
                String name      = ((String) bountyTableModel.getValueAt(i, 0)).trim();
                BigDecimal credit = new BigDecimal(((String) bountyTableModel.getValueAt(i, 1)).trim())
                                        .divide(new BigDecimal("100"));
                BigDecimal check  = new BigDecimal(((String) bountyTableModel.getValueAt(i, 2)).trim())
                                        .divide(new BigDecimal("100"));
                if (name.isEmpty()) {
                    JOptionPane.showMessageDialog(owner,
                            "Row " + (i + 1) + ": card name is empty.",
                            "Invalid Input", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                newBounties.add(new BountyCard(name, credit, check));
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(owner,
                        "Row " + (i + 1) + ": " + ex.getMessage(),
                        "Invalid Input", JOptionPane.ERROR_MESSAGE);
                return;
            }
        }
        background.run(owner, "Saving bounties", () -> buyRateService.saveBounties(newBounties), () -> {
            load();
            bountiesStatusLabel.setText("Bounties saved on this computer.");
            updateRatesSyncStatus.run();
            bountiesStatusLabel.setForeground(new Color(0, 150, 0));
        });
    }

    /** Exports the current bounty table contents to a user-chosen CSV file. */
    private void exportBountiesCsv() {
        if (bountyTable.isEditing() && !bountyTable.getCellEditor().stopCellEditing()) return;
        if (bountyTableModel.getRowCount() == 0) {
            JOptionPane.showMessageDialog(owner, "No bounties to export.",
                    "Export CSV", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Export Bounties CSV");
        chooser.setSelectedFile(new File("bounties.csv"));
        chooser.setFileFilter(new FileNameExtensionFilter("CSV files (*.csv)", "csv"));
        if (chooser.showSaveDialog(owner) != JFileChooser.APPROVE_OPTION) return;

        File file = chooser.getSelectedFile();
        if (!file.getName().toLowerCase().endsWith(".csv")) {
            file = new File(file.getAbsolutePath() + ".csv");
        }
        exportBountiesCsv(file);
    }

    /** Captures the table on the EDT, then writes the file off it. */
    void exportBountiesCsv(File file) {
        try {
            List<BountyCard> bounties = new ArrayList<>();
            for (int i = 0; i < bountyTableModel.getRowCount(); i++) {
                try {
                    String name = ((String) bountyTableModel.getValueAt(i, 0)).trim();
                    BigDecimal credit = new BigDecimal(((String) bountyTableModel.getValueAt(i, 1)).trim()).movePointLeft(2);
                    BigDecimal check = new BigDecimal(((String) bountyTableModel.getValueAt(i, 2)).trim()).movePointLeft(2);
                    bounties.add(new BountyCard(name, credit, check));
                } catch (IllegalArgumentException ex) {
                    throw new IOException("Invalid bounty in row " + (i + 1) + ": " + ex.getMessage(), ex);
                }
            }
            com.cardpricer.gui.BackgroundOperation.compute(background, owner, "Exporting bounties",
                    () -> { buyRateService.exportBountyCsv(file, bounties); return file.getName(); },
                    name -> {
                        bountiesStatusLabel.setText("Exported to " + name);
                        bountiesStatusLabel.setForeground(new Color(0, 150, 0));
                    }, this::showExportFailure);
        } catch (IOException ex) {
            showExportFailure(ex);
        }
    }

    private void showExportFailure(IOException ex) {
        JOptionPane.showMessageDialog(owner, "Export failed: " + ex.getMessage(),
                "Export Error", JOptionPane.ERROR_MESSAGE);
    }
}
