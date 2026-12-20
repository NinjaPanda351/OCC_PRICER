package com.cardpricer.gui.panel.preferences;

import com.cardpricer.gui.BackgroundOperation;
import com.cardpricer.model.BuyRateRule;
import com.cardpricer.service.BuyRateService;
import com.cardpricer.util.AppTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** The Buy Rates tab: tiered rules and shared-folder sync, above the {@link BountySection}. */
public final class BuyRatesTab {

    private final Supplier<Component> owner;
    private final BackgroundOperation.Runner background;
    private final BuyRateService buyRateService = new BuyRateService();
    private DefaultTableModel rulesTableModel;
    private JLabel buyRatesStatusLabel;
    private JTable rulesTable;
    private JLabel ratesSyncStatusLabel;
    private boolean ratesSyncPending;
    private int ratesSyncTicks;
    private final Timer ratesSyncTimer = new Timer(1000, e -> {
        updateRatesSyncStatus();
        if (++ratesSyncTicks >= 15) requestRatesSync();
    });
    private final BountySection bounties;

    public BuyRatesTab(Supplier<Component> owner, BackgroundOperation.Runner background) {
        this.owner = owner;
        this.background = background;
        this.bounties = new BountySection(owner.get(), buyRateService, background,
                this::reviewSharedRates, this::updateRatesSyncStatus);
    }

    /** Checks the shared rates now and then periodically, while the screen is shown. */
    public void startSync() {
        requestRatesSync();
        ratesSyncTimer.start();
    }

    public void stopSync() {
        ratesSyncTimer.stop();
    }

    public void importBountyCsv(File file) {
        bounties.importBountyCsv(file);
    }

    public void exportBountiesCsv(File file) {
        bounties.exportBountiesCsv(file);
    }

    public void requestRatesSync() {
        if (ratesSyncPending) return;
        ratesSyncPending=true;
        ratesSyncTicks=0;
        new SwingWorker<Void,Void>() {
            protected Void doInBackground() { buyRateService.pollSharedFolder(); return null; }
            protected void done() { ratesSyncPending=false; updateRatesSyncStatus(); }
        }.execute();
    }

    private void updateRatesSyncStatus() {
        if (ratesSyncStatusLabel==null) return;
        String status=buyRateService.getSyncStatus();
        ratesSyncStatusLabel.setText("Shared rates: "+status);
        ratesSyncStatusLabel.setToolTipText(status);
        ratesSyncStatusLabel.setForeground(status.startsWith("conflict") || status.startsWith("pending")
                ? AppTheme.color("Component.warning.focusedBorderColor", new Color(0xB9770E)) : UIManager.getColor("Label.foreground"));
    }

    private void reviewSharedRates() {
        com.cardpricer.gui.dialog.RateConflictDialog.show(owner.get(), buyRateService, () -> {
            loadRulesIntoTable(); bounties.load();
            buyRatesStatusLabel.setText("Saved rates reloaded.");
            bounties.showStatus("Saved bounties reloaded.");
            updateRatesSyncStatus();
        });
    }

    public JPanel create() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(15, 10, 10, 10));

        // --- Section 1: Tiered Rules ---
        JPanel rulesSection = new JPanel(new BorderLayout(8, 8));
        rulesSection.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("Tiered Buy Rates"),
                new EmptyBorder(10, 10, 10, 10)
        ));

        rulesTableModel = new DefaultTableModel(
                new String[]{"Min Price ($)", "Credit (%)", "Check (%)"}, 0) {
            @Override
            public Class<?> getColumnClass(int col) { return String.class; }
        };
        rulesTable = new JTable(rulesTableModel);
        rulesTable.setRowHeight(24);
        rulesTable.getTableHeader().setReorderingAllowed(false);
        JScrollPane rulesScroll = new com.cardpricer.gui.ResponsiveTableScroll(rulesTable, 110, 110, 110, 110);
        rulesScroll.setPreferredSize(new Dimension(500, 160));
        rulesSection.add(rulesScroll, BorderLayout.CENTER);

        // Buttons row
        JPanel rulesBtns = new JPanel(new com.cardpricer.gui.WrapLayout(FlowLayout.LEFT, 8, 0));

        JButton addRowBtn = new JButton("Add Row");
        addRowBtn.addActionListener(e -> rulesTableModel.addRow(new String[]{"0.00", "50", "40"}));

        JButton removeRowBtn = AppTheme.dangerButton("Remove Selected");
        removeRowBtn.addActionListener(e -> {
            int row = rulesTable.getSelectedRow();
            if (row < 0) return;
            String minVal = (String) rulesTableModel.getValueAt(row, 0);
            try {
                if (new BigDecimal(minVal.trim()).compareTo(BigDecimal.ZERO) == 0) {
                    JOptionPane.showMessageDialog(owner.get(),
                            "The $0.00 catch-all row cannot be removed.",
                            "Protected Row", JOptionPane.WARNING_MESSAGE);
                    return;
                }
            } catch (NumberFormatException ignored) {}
            rulesTableModel.removeRow(row);
        });

        JButton saveRulesBtn = AppTheme.primaryButton("Save Rules");
        saveRulesBtn.addActionListener(e -> saveRules());

        buyRatesStatusLabel = new JLabel(" ");
        buyRatesStatusLabel.setFont(buyRatesStatusLabel.getFont().deriveFont(Font.ITALIC, 11f));

        rulesBtns.add(addRowBtn);
        rulesBtns.add(removeRowBtn);
        rulesBtns.add(saveRulesBtn);
        JButton reloadRates=new JButton("Reload saved rates");
        reloadRates.addActionListener(e -> {
            com.cardpricer.gui.BackgroundOperation.run(owner.get(), "Reloading rates", buyRateService::reload, () -> {
                loadRulesIntoTable(); bounties.load();
                buyRatesStatusLabel.setText("Saved rates reloaded.");
                bounties.showStatus("Saved bounties reloaded.");
                requestRatesSync();
            });
        });
        rulesBtns.add(reloadRates);
        JButton resolveRates = new JButton("Review shared rates…");
        resolveRates.addActionListener(e -> reviewSharedRates());
        rulesBtns.add(resolveRates);
        rulesBtns.add(buyRatesStatusLabel);
        rulesSection.add(rulesBtns, BorderLayout.SOUTH);

        JLabel rulesHelp = new JLabel(
                "<html>Rules are evaluated from highest to lowest threshold — first match wins.<br>"
                + "The <b>$0.00</b> row is the catch-all and cannot be removed. "
                + "Rates are entered as whole percentages (e.g. 60 for 60%).</html>");
        rulesHelp.setFont(rulesHelp.getFont().deriveFont(Font.ITALIC, 11f));
        rulesHelp.setForeground(UIManager.getColor("Label.disabledForeground"));
        rulesSection.add(rulesHelp, BorderLayout.NORTH);

        rulesSection.setAlignmentX(Component.LEFT_ALIGNMENT);
        rulesSection.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));

        JPanel bountySection = bounties.create();

        JPanel syncPanel=new JPanel(new com.cardpricer.gui.WrapLayout(FlowLayout.LEFT,8,0));
        ratesSyncStatusLabel=new JLabel();
        updateRatesSyncStatus();
        JButton syncRatesBtn=new JButton("Sync now");
        syncRatesBtn.addActionListener(e -> requestRatesSync());
        syncPanel.add(syncRatesBtn);
        syncPanel.add(ratesSyncStatusLabel);
        syncPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(syncPanel);
        panel.add(Box.createVerticalStrut(12));
        panel.add(rulesSection);
        panel.add(Box.createVerticalStrut(12));
        panel.add(bountySection);
        panel.add(Box.createVerticalGlue());

        // Populate tables from saved prefs
        loadRulesIntoTable();
        bounties.load();

        return panel;
    }

    /** Populates the tiered-rules table from the current BuyRateService state. */
    private void loadRulesIntoTable() {
        if (rulesTableModel == null) return;
        rulesTableModel.setRowCount(0);
        for (BuyRateRule rule : buyRateService.getRules()) {
            // Display rates as whole percentages
            String minStr    = rule.thresholdMin.toPlainString();
            String creditStr = rule.creditRate.multiply(new BigDecimal("100"))
                                   .stripTrailingZeros().toPlainString();
            String checkStr  = rule.checkRate.multiply(new BigDecimal("100"))
                                   .stripTrailingZeros().toPlainString();
            rulesTableModel.addRow(new String[]{minStr, creditStr, checkStr});
        }
    }

    /** Reads the rules table, validates, and persists via BuyRateService. */
    private void saveRules() {
        if (rulesTable.isEditing() && !rulesTable.getCellEditor().stopCellEditing()) return;
        List<BuyRateRule> newRules = new ArrayList<>();
        for (int i = 0; i < rulesTableModel.getRowCount(); i++) {
            try {
                BigDecimal min    = new BigDecimal(((String) rulesTableModel.getValueAt(i, 0)).trim());
                BigDecimal credit = new BigDecimal(((String) rulesTableModel.getValueAt(i, 1)).trim())
                                        .divide(new BigDecimal("100"));
                BigDecimal check  = new BigDecimal(((String) rulesTableModel.getValueAt(i, 2)).trim())
                                        .divide(new BigDecimal("100"));
                newRules.add(new BuyRateRule(min, credit, check));
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(owner.get(),
                        "Row " + (i + 1) + " contains invalid numbers. Please correct and try again.",
                        "Invalid Input", JOptionPane.ERROR_MESSAGE);
                return;
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(owner.get(),
                        "Row " + (i + 1) + ": " + ex.getMessage(),
                        "Invalid Rate", JOptionPane.ERROR_MESSAGE);
                return;
            }
        }

        background.run(owner.get(), "Saving rates", () -> buyRateService.saveRules(newRules), () -> {
            buyRatesStatusLabel.setText("Rules saved on this computer.");
            updateRatesSyncStatus();
            buyRatesStatusLabel.setForeground(new Color(0, 150, 0));
        });
    }
}
