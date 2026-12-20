package com.cardpricer.gui.panel;

import com.cardpricer.gui.HelpButton;
import com.cardpricer.gui.ShortcutHelpDialog;
import com.cardpricer.model.BountyCard;
import com.cardpricer.util.AppTheme;
import com.cardpricer.model.BuyRateRule;
import com.cardpricer.service.AppSettings;
import com.cardpricer.service.BuyRateService;
import com.cardpricer.service.ScryfallCatalogService;
import com.formdev.flatlaf.*;
import com.formdev.flatlaf.themes.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.prefs.Preferences;

/**
 * Panel for application preferences and settings.
 */
public class PreferencesPanel extends JPanel {

    private static final System.Logger LOG = System.getLogger(PreferencesPanel.class.getName());

    private static final String   HELP_TITLE = "Preferences — Help";
    private static final String[] HELP_COLS  = {"Setting", "Description"};
    private static final String[][] HELP_ROWS = {
        {"--- Appearance", ""},
        {"Theme",           "Select and apply a UI colour theme instantly"},
        {"--- Network", ""},
        {"Shared Folder",   "Path to a network folder shared across workstations"},
        {"Browse",          "Pick the shared folder via a folder chooser"},
        {"Test Connection", "Verify the folder exists and is writable"},
        {"Save",            "Persist the shared folder path"},
        {"--- Buy Rates — Rules", ""},
        {"Min Price ($)",   "Cards above this value use this row's rates"},
        {"Credit % / Check %", "Payout percentages for this price tier"},
        {"$0.00 row",       "Catch-all rate — cannot be removed"},
        {"Save Rules",      "Persist rule changes to disk"},
        {"--- Buy Rates — Bounties", ""},
        {"Add Bounty",      "Override buy rate for a specific card by name"},
        {"Import CSV",      "Bulk-import bounties: CARD NAME,CREDIT%,CHECK%"},
        {"Import and Add",  "Merge CSV rows — existing names overwritten"},
        {"Import and Replace", "Clear all bounties first, then import"},
        {"Export CSV",      "Export current bounty table to a CSV file"},
        {"Save Bounties",   "Persist bounty changes to disk"},
        {"--- Card Catalog", ""},
        {"Download Catalog", "Download the full Scryfall card list for instant paste-import (~30 MB download)"},
        {"Load into Memory", "Load an existing catalog file into memory for this session"},
    };

    /**
     * Functional interface for a theme-application action that may throw a checked exception.
     */
    @FunctionalInterface
    interface ThemeApplier {
        void apply() throws Exception;
    }

    private static final Preferences prefs = Preferences.userNodeForPackage(PreferencesPanel.class);
    private static final String THEME_KEY              = "app.theme";

    /**
     * Registry mapping theme display names to their application actions.
     * Evaluated lazily at class-load time; new themes can be added here without
     * modifying {@link #applyThemeByName(String)}.
     */
    static final Map<String, ThemeApplier> THEME_REGISTRY = new LinkedHashMap<>();

    static {
        THEME_REGISTRY.put(com.cardpricer.util.MidnightLaf.NAME, com.cardpricer.util.MidnightLaf::setup);
        // Core FlatLaf themes
        THEME_REGISTRY.put("FlatLaf Dark",        FlatDarkLaf::setup);
        THEME_REGISTRY.put("FlatLaf Light",       FlatLightLaf::setup);
        THEME_REGISTRY.put("FlatLaf Darcula",     FlatDarculaLaf::setup);
        THEME_REGISTRY.put("FlatLaf IntelliJ",    FlatIntelliJLaf::setup);
        THEME_REGISTRY.put("FlatLaf macOS Dark",  FlatMacDarkLaf::setup);
        THEME_REGISTRY.put("FlatLaf macOS Light", FlatMacLightLaf::setup);

        // IntelliJ Themes Pack (requires flatlaf-intellij-themes.jar)
        THEME_REGISTRY.put("Arc",                     () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatArcIJTheme"));
        THEME_REGISTRY.put("Arc Orange",              () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatArcOrangeIJTheme"));
        THEME_REGISTRY.put("Arc Dark",                () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatArcDarkIJTheme"));
        THEME_REGISTRY.put("Arc Dark Orange",         () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatArcDarkOrangeIJTheme"));
        THEME_REGISTRY.put("Carbon",                  () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatCarbonIJTheme"));
        THEME_REGISTRY.put("Cobalt 2",                () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatCobalt2IJTheme"));
        THEME_REGISTRY.put("Cyan Light",              () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatCyanLightIJTheme"));
        THEME_REGISTRY.put("Dark Flat",               () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatDarkFlatIJTheme"));
        THEME_REGISTRY.put("Dark Purple",             () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatDarkPurpleIJTheme"));
        THEME_REGISTRY.put("Dracula",                 () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatDraculaIJTheme"));
        THEME_REGISTRY.put("Gradianto Dark Fuchsia",  () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatGradiantoDarkFuchsiaIJTheme"));
        THEME_REGISTRY.put("Gradianto Deep Ocean",    () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatGradiantoDeepOceanIJTheme"));
        THEME_REGISTRY.put("Gradianto Midnight Blue", () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatGradiantoMidnightBlueIJTheme"));
        THEME_REGISTRY.put("Gradianto Nature Green",  () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatGradiantoNatureGreenIJTheme"));
        THEME_REGISTRY.put("Gruvbox Dark Hard",       () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatGruvboxDarkHardIJTheme"));
        THEME_REGISTRY.put("Hiberbee Dark",           () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatHiberbeeDarkIJTheme"));
        THEME_REGISTRY.put("High Contrast",           () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatHighContrastIJTheme"));
        THEME_REGISTRY.put("Light Flat",              () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatLightFlatIJTheme"));
        THEME_REGISTRY.put("Material Design Dark",    () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatMaterialDesignDarkIJTheme"));
        THEME_REGISTRY.put("Monocai",                 () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatMonocaiIJTheme"));
        THEME_REGISTRY.put("Monokai Pro",             () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatMonokaiProIJTheme"));
        THEME_REGISTRY.put("Nord",                    () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatNordIJTheme"));
        THEME_REGISTRY.put("One Dark",                () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatOneDarkIJTheme"));
        THEME_REGISTRY.put("Solarized Dark",          () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatSolarizedDarkIJTheme"));
        THEME_REGISTRY.put("Solarized Light",         () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatSolarizedLightIJTheme"));
        THEME_REGISTRY.put("Spacegray",               () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatSpacegrayIJTheme"));
        THEME_REGISTRY.put("Vuesion",                 () -> UIManager.setLookAndFeel("com.formdev.flatlaf.intellijthemes.FlatVuesionIJTheme"));
    }

    // Available themes (derived from registry keys to keep a single source of truth)
    private static final String[] THEMES = THEME_REGISTRY.keySet().toArray(new String[0]);

    private JComboBox<String> themeCombo;
    private JButton applyButton;
    private JTextField sharedFolderField;
    com.cardpricer.gui.BackgroundOperation.Runner background=com.cardpricer.gui.BackgroundOperation::run;

    // Card Catalog tab state
    private JLabel     catalogStatusLabel;
    private JLabel     catalogAgeLabel;
    private JProgressBar catalogProgressBar;
    private JLabel     catalogProgressLabel;
    private JButton    downloadCatalogBtn;
    private JButton    loadCatalogBtn;

    // Buy Rates tab state
    private final BuyRateService buyRateService = new BuyRateService();
    private DefaultTableModel rulesTableModel;
    private JLabel buyRatesStatusLabel;
    private JTable rulesTable;
    private DefaultTableModel bountyTableModel;
    private JTable bountyTable;
    private JLabel bountiesStatusLabel;
    private JLabel ratesSyncStatusLabel;
    private boolean ratesSyncPending;
    private int ratesSyncTicks;
    private final Timer ratesSyncTimer = new Timer(1000, e -> {
        updateRatesSyncStatus();
        if (++ratesSyncTicks >= 15) requestRatesSync();
    });

    /** Constructs the preferences panel and initialises the Appearance and Network tabs. */
    public PreferencesPanel() {
        setLayout(new BorderLayout(15, 15));
        setBorder(new EmptyBorder(16, 20, 14, 20));

        add(createTopPanel(), BorderLayout.NORTH);
        add(createTabbedSettings(), BorderLayout.CENTER);
    }

    @Override public void addNotify() {
        super.addNotify();
        requestRatesSync();
        ratesSyncTimer.start();
    }

    @Override public void removeNotify() {
        ratesSyncTimer.stop();
        super.removeNotify();
    }

    private void requestRatesSync() {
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
        com.cardpricer.gui.dialog.RateConflictDialog.show(this, buyRateService, () -> {
            loadRulesIntoTable(); loadBountiesIntoTable();
            buyRatesStatusLabel.setText("Saved rates reloaded.");
            bountiesStatusLabel.setText("Saved bounties reloaded.");
            updateRatesSyncStatus();
        });
    }

    private JPanel createTopPanel() {
        JPanel titlePanel = AppTheme.panelHeader("Preferences",
                "Appearance, network & buy rates");

        JButton helpBtn = HelpButton.create();
        helpBtn.setToolTipText("How to use this screen");
        helpBtn.addActionListener(e ->
                ShortcutHelpDialog.show(SwingUtilities.getWindowAncestor(this),
                        HELP_TITLE, HELP_COLS, HELP_ROWS));

        JPanel panel = new JPanel(new BorderLayout(10, 0));
        panel.add(titlePanel, BorderLayout.CENTER);
        JPanel headerActions = AppTheme.transparent(new com.cardpricer.gui.WrapLayout(FlowLayout.RIGHT, 0, 0));
        headerActions.add(helpBtn);
        panel.add(headerActions, BorderLayout.EAST);

        return panel;
    }

    private JTabbedPane createTabbedSettings() {
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Appearance",   com.cardpricer.gui.ScrollablePage.wrap(createAppearanceTab()));
        tabs.addTab("Network",      com.cardpricer.gui.ScrollablePage.wrap(createNetworkTab()));
        tabs.addTab("Buy Rates",    com.cardpricer.gui.ScrollablePage.wrap(createBuyRatesTab()));
        tabs.addTab("POS Profile",  com.cardpricer.gui.ScrollablePage.wrap(new PosProfilePanel()));
        tabs.addTab("Card Catalog", com.cardpricer.gui.ScrollablePage.wrap(createCatalogTab()));
        return tabs;
    }

    private JPanel createAppearanceTab() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(15, 10, 10, 10));

        JPanel themeSection = createThemeSection();
        themeSection.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(themeSection);
        panel.add(Box.createVerticalGlue());
        return panel;
    }

    private JPanel createNetworkTab() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(15, 10, 10, 10));

        JPanel section = new JPanel(new GridBagLayout());
        section.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("Shared Trades Folder"),
                new EmptyBorder(12, 12, 12, 12)
        ));
        section.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 5, 5, 5);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Row 0: label + field + Browse button
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        section.add(new JLabel("Folder path:"), gbc);

        gbc.gridx = 1; gbc.weightx = 1.0;
        sharedFolderField = new JTextField(AppSettings.sharedTradesFolder(), 28);
        sharedFolderField.setToolTipText("e.g. \\\\PC-NAME\\Trades");
        section.add(sharedFolderField, gbc);

        gbc.gridx = 2; gbc.weightx = 0;
        JButton browseBtn = new JButton("Browse...");

        browseBtn.addActionListener(e -> browseForSharedFolder(browseBtn));
        section.add(browseBtn, gbc);

        // Row 1: help text
        gbc.gridx = 0; gbc.gridy = 1; gbc.gridwidth = 3; gbc.weightx = 1.0;
        JLabel helpLabel = new JLabel("<html>Set to a shared network folder (e.g. <code>\\\\PC-NAME\\Trades</code>) so all computers read/write the same trade files.</html>");
        helpLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        helpLabel.setFont(helpLabel.getFont().deriveFont(Font.ITALIC, 11f));
        section.add(helpLabel, gbc);

        // Row 2: Test + Save buttons
        gbc.gridy = 2; gbc.gridwidth = 3;
        JPanel btnRow = new JPanel(new com.cardpricer.gui.WrapLayout(FlowLayout.LEFT, 8, 0));
        btnRow.setOpaque(false);

        JButton saveBtn = AppTheme.primaryButton("Save");
        saveBtn.addActionListener(e -> saveSharedFolder());

        JButton testBtn = new JButton("Test Connection");

        testBtn.addActionListener(e -> testSharedFolder());

        btnRow.add(saveBtn);
        btnRow.add(testBtn);
        section.add(btnRow, gbc);

        section.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(section);

        JPanel conditions = new JPanel(new BorderLayout(0, 6));
        conditions.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder("Condition prices"), new EmptyBorder(12, 12, 12, 12)));
        JCheckBox useTcgplayer = new JCheckBox("Use TCGplayer's price for LP, MP, HP and DMG cards", com.cardpricer.service.ConditionPricing.enabledInSettings());
        useTcgplayer.addActionListener(e -> com.cardpricer.service.ConditionPricing.setEnabledInSettings(useTcgplayer.isSelected()));
        JLabel conditionHelp = new JLabel("<html>Real prices per condition come from TCGplayer (through tcgtracking.com) and need at least "
                + com.cardpricer.service.ConditionPricing.MIN_LISTINGS + " listings. Otherwise the condition percentage is used and the line is marked with a warning. "
                + "Applies to the next price; open trades keep their prices unless you change a condition.</html>");
        conditionHelp.setForeground(UIManager.getColor("Label.disabledForeground"));
        conditionHelp.setFont(conditionHelp.getFont().deriveFont(Font.ITALIC, 11f));
        conditions.add(useTcgplayer, BorderLayout.NORTH);
        conditions.add(conditionHelp, BorderLayout.CENTER);
        conditions.setAlignmentX(Component.LEFT_ALIGNMENT);
        conditions.setMaximumSize(new Dimension(Integer.MAX_VALUE, conditions.getPreferredSize().height + 20));
        panel.add(Box.createVerticalStrut(10));
        panel.add(conditions);
        JCheckBox askFlagged = new JCheckBox("Ask before saving trades with flagged prices", askBeforeSavingFlagged());
        askFlagged.addActionListener(e -> java.util.prefs.Preferences.userNodeForPackage(PreferencesPanel.class)
                .putBoolean(ASK_FLAGGED_KEY, askFlagged.isSelected()));
        askFlagged.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(Box.createVerticalStrut(10));
        panel.add(askFlagged);
        panel.add(Box.createVerticalGlue());
        return panel;
    }

    private void browseForSharedFolder(JButton browseButton) {
        String current = sharedFolderField.getText().trim();
        if (current.isEmpty()) { chooseSharedFolder(null); return; }
        File dir = new File(current);
        browseButton.setEnabled(false);
        // File.exists() on an unreachable UNC path can block for 30+ seconds.
        java.util.function.Consumer<Boolean> open = exists -> {
            browseButton.setEnabled(true);
            if (isShowing()) chooseSharedFolder(exists ? dir : null);
        };
        if (!com.cardpricer.gui.BackgroundOperation.start(this, dir::exists, open, failure -> open.accept(false)))
            browseButton.setEnabled(true);
    }

    private void chooseSharedFolder(File start) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("Select Shared Trades Folder");
        if (start != null) chooser.setCurrentDirectory(start);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            sharedFolderField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void saveSharedFolder() {
        String path = sharedFolderField.getText().trim();
        AppSettings.setSharedTradesFolder(path);
        requestRatesSync();
        JOptionPane.showMessageDialog(this,
                "Shared folder saved:\n" + (path.isEmpty() ? "(none)" : path),
                "Saved", JOptionPane.INFORMATION_MESSAGE);
    }

    private void testSharedFolder() {
        String path = sharedFolderField.getText().trim();
        if (path.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No folder path entered.", "Test", JOptionPane.WARNING_MESSAGE);
            return;
        }
        // Run all network I/O on a background thread — File.exists() on a UNC path can
        // block for 30+ seconds when the host is unreachable (ethernet↔WiFi routing).
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                ExecutorService exec = Executors.newSingleThreadExecutor();
                try {
                    File dir = new File(path);
                    boolean exists;
                    try {
                        exists = exec.submit(() -> dir.exists() && dir.isDirectory())
                                .get(5, TimeUnit.SECONDS);
                    } catch (TimeoutException e) {
                        return "TIMEOUT";
                    }
                    if (!exists) return "NOT_FOUND";
                    Path tmp = Files.createTempFile(dir.toPath(), ".occ_test_", ".tmp");
                    Files.delete(tmp);
                    return "OK";
                } catch (IOException ex) {
                    return "NOT_WRITABLE:" + ex.getMessage();
                } catch (Exception ex) {
                    return "ERROR:" + ex.getMessage();
                } finally {
                    exec.shutdownNow();
                }
            }
            @Override
            protected void done() {
                String result;
                try { result = get(); } catch (Exception ex) { result = "ERROR:" + ex.getMessage(); }
                switch (result) {
                    case "OK" -> JOptionPane.showMessageDialog(PreferencesPanel.this,
                            "Connection OK — folder is accessible and writable.",
                            "Test Passed", JOptionPane.INFORMATION_MESSAGE);
                    case "TIMEOUT" -> JOptionPane.showMessageDialog(PreferencesPanel.this,
                            "Connection timed out — the folder may be unreachable:\n" + path,
                            "Test Failed", JOptionPane.ERROR_MESSAGE);
                    case "NOT_FOUND" -> JOptionPane.showMessageDialog(PreferencesPanel.this,
                            "Path does not exist or is not a folder:\n" + path,
                            "Test Failed", JOptionPane.ERROR_MESSAGE);
                    default -> {
                        String detail = result.startsWith("NOT_WRITABLE:") ? result.substring(13)
                                      : result.startsWith("ERROR:")         ? result.substring(6)
                                      : result;
                        JOptionPane.showMessageDialog(PreferencesPanel.this,
                                "Folder exists but is not writable:\n" + detail,
                                "Test Failed", JOptionPane.ERROR_MESSAGE);
                    }
                }
            }
        }.execute();
    }

    /** Returns the configured shared trades folder, or null/empty if not set. */
    public static final String ASK_FLAGGED_KEY = "askBeforeSavingFlagged";

    /** Whether saving a trade with flagged prices asks for confirmation first (default on). */
    public static boolean askBeforeSavingFlagged() {
        return java.util.prefs.Preferences.userNodeForPackage(PreferencesPanel.class).getBoolean(ASK_FLAGGED_KEY, true);
    }

    public static String getSharedTradesFolder() {
        return AppSettings.sharedTradesFolder();
    }

    // -------------------------------------------------------------------------
    // Buy Rates tab
    // -------------------------------------------------------------------------

    private JPanel createBuyRatesTab() {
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
                    JOptionPane.showMessageDialog(this,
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
            com.cardpricer.gui.BackgroundOperation.run(this, "Reloading rates", buyRateService::reload, () -> {
                loadRulesIntoTable(); loadBountiesIntoTable();
                buyRatesStatusLabel.setText("Saved rates reloaded.");
                bountiesStatusLabel.setText("Saved bounties reloaded.");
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

        // --- Section 2: Bounty Cards ---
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
        reviewBountiesBtn.addActionListener(e -> reviewSharedRates());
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
        loadBountiesIntoTable();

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
                JOptionPane.showMessageDialog(this,
                        "Row " + (i + 1) + " contains invalid numbers. Please correct and try again.",
                        "Invalid Input", JOptionPane.ERROR_MESSAGE);
                return;
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(this,
                        "Row " + (i + 1) + ": " + ex.getMessage(),
                        "Invalid Rate", JOptionPane.ERROR_MESSAGE);
                return;
            }
        }

        com.cardpricer.gui.BackgroundOperation.run(this, "Saving rates", () -> buyRateService.saveRules(newRules), () -> {
            buyRatesStatusLabel.setText("Rules saved on this computer.");
            updateRatesSyncStatus();
            buyRatesStatusLabel.setForeground(new Color(0, 150, 0));
        });
    }

    /** Populates the bounty table from the current BuyRateService state. */
    private void loadBountiesIntoTable() {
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

        int result = JOptionPane.showConfirmDialog(this, dialogPanel,
                "Add Bounty Card", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (result != JOptionPane.OK_OPTION) return;

        String name = nameField.getText().trim();
        if (name.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Card name cannot be empty.",
                    "Invalid Input", JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            new BigDecimal(creditField.getText().trim());
            new BigDecimal(checkField.getText().trim());
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Credit and Check must be valid numbers.",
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
            int overwrite = JOptionPane.showConfirmDialog(this,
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
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;

        importBountyCsv(chooser.getSelectedFile());
    }

    /** Parses off the EDT, then asks how to import the rows. */
    void importBountyCsv(File file) {
        com.cardpricer.gui.BackgroundOperation.compute(background, this, "Reading bounty CSV",
                () -> buyRateService.parseBountyCsv(file), this::importBounties,
                ex -> JOptionPane.showMessageDialog(this,
                        "Failed to parse CSV:\n" + ex.getMessage(),
                        "Import Error", JOptionPane.ERROR_MESSAGE));
    }

    private void importBounties(List<BountyCard> parsed) {
        if (parsed.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No valid bounty rows found in the file.",
                    "Import", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        // Ask user: Add (merge) or Replace
        String[] options = {"Import and Add", "Import and Replace", "Cancel"};
        int choice = JOptionPane.showOptionDialog(this,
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
                    JOptionPane.showMessageDialog(this,
                            "Row " + (i + 1) + ": card name is empty.",
                            "Invalid Input", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                newBounties.add(new BountyCard(name, credit, check));
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(this,
                        "Row " + (i + 1) + ": " + ex.getMessage(),
                        "Invalid Input", JOptionPane.ERROR_MESSAGE);
                return;
            }
        }
        com.cardpricer.gui.BackgroundOperation.run(this, "Saving bounties", () -> buyRateService.saveBounties(newBounties), () -> {
            loadBountiesIntoTable();
            bountiesStatusLabel.setText("Bounties saved on this computer.");
            updateRatesSyncStatus();
            bountiesStatusLabel.setForeground(new Color(0, 150, 0));
        });
    }

    /** Exports the current bounty table contents to a user-chosen CSV file. */
    private void exportBountiesCsv() {
        if (bountyTable.isEditing() && !bountyTable.getCellEditor().stopCellEditing()) return;
        if (bountyTableModel.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "No bounties to export.",
                    "Export CSV", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Export Bounties CSV");
        chooser.setSelectedFile(new File("bounties.csv"));
        chooser.setFileFilter(new FileNameExtensionFilter("CSV files (*.csv)", "csv"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;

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
            com.cardpricer.gui.BackgroundOperation.compute(background, this, "Exporting bounties",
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
        JOptionPane.showMessageDialog(this, "Export failed: " + ex.getMessage(),
                "Export Error", JOptionPane.ERROR_MESSAGE);
    }

    // -------------------------------------------------------------------------
    // Card Catalog tab
    // -------------------------------------------------------------------------

    private JPanel createCatalogTab() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(15, 10, 10, 10));

        // ── Status section ────────────────────────────────────────────────────
        JPanel statusSection = new JPanel(new GridBagLayout());
        statusSection.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("Catalog Status"),
                new EmptyBorder(10, 12, 10, 12)));
        statusSection.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        statusSection.setAlignmentX(Component.LEFT_ALIGNMENT);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets  = new Insets(4, 5, 4, 5);
        gbc.anchor  = GridBagConstraints.WEST;
        gbc.fill    = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        statusSection.add(new JLabel("Status:"), gbc);
        gbc.gridx = 1; gbc.weightx = 1.0;
        catalogStatusLabel = new JLabel("Checking\u2026");
        statusSection.add(catalogStatusLabel, gbc);

        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0;
        statusSection.add(new JLabel("Last updated:"), gbc);
        gbc.gridx = 1; gbc.weightx = 1.0;
        catalogAgeLabel = new JLabel("\u2014");
        catalogAgeLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        statusSection.add(catalogAgeLabel, gbc);

        panel.add(statusSection);
        panel.add(Box.createVerticalStrut(10));

        // ── Description / warning ─────────────────────────────────────────────
        JLabel descLabel = new JLabel(
                "<html>The card catalog downloads Scryfall\u2019s full card list (~30\u00a0MB download, "
                + "~15\u00a0MB saved to disk).<br>Once loaded, paste-import resolves all cards "
                + "instantly without individual API calls.</html>");
        descLabel.setFont(descLabel.getFont().deriveFont(Font.ITALIC, 11f));
        descLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        descLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(descLabel);
        panel.add(Box.createVerticalStrut(12));

        // ── Buttons row ───────────────────────────────────────────────────────
        JPanel btnRow = new JPanel(new com.cardpricer.gui.WrapLayout(FlowLayout.LEFT, 8, 0));
        btnRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        downloadCatalogBtn = AppTheme.primaryButton("Download / Refresh Catalog");
        downloadCatalogBtn.addActionListener(e -> startCatalogDownload());

        loadCatalogBtn = new JButton("Load into Memory");

        loadCatalogBtn.addActionListener(e -> startCatalogLoad());

        btnRow.add(downloadCatalogBtn);
        btnRow.add(loadCatalogBtn);
        panel.add(btnRow);
        panel.add(Box.createVerticalStrut(10));

        // ── Progress area (hidden until an operation starts) ──────────────────
        JPanel progressSection = new JPanel(new BorderLayout(0, 4));
        progressSection.setAlignmentX(Component.LEFT_ALIGNMENT);
        progressSection.setMaximumSize(new Dimension(Integer.MAX_VALUE, 60));

        catalogProgressLabel = new JLabel(" ");
        catalogProgressLabel.setFont(catalogProgressLabel.getFont().deriveFont(Font.ITALIC, 11f));
        catalogProgressBar   = new JProgressBar(0, 100);
        catalogProgressBar.setStringPainted(true);
        catalogProgressBar.setIndeterminate(true);
        catalogProgressBar.setVisible(false);
        catalogProgressLabel.setVisible(false);

        progressSection.add(catalogProgressLabel, BorderLayout.NORTH);
        progressSection.add(catalogProgressBar,   BorderLayout.CENTER);
        panel.add(progressSection);
        panel.add(Box.createVerticalGlue());

        // Populate status immediately
        refreshCatalogStatus();
        return panel;
    }

    /** Refreshes the catalog status labels from the current ScryfallCatalogService state. */
    private void refreshCatalogStatus() {
        ScryfallCatalogService catalog = ScryfallCatalogService.getInstance();

        if (catalog.isLoaded()) {
            catalogStatusLabel.setText("Loaded in memory \u2014 "
                    + String.format("%,d", catalog.getCardCount()) + " cards");
            catalogStatusLabel.setForeground(AppTheme.SUCCESS);
            if (catalog.getAmbiguousLegacyKeys() > 0) {
                catalogStatusLabel.setText(catalogStatusLabel.getText() + "; " + catalog.getAmbiguousLegacyKeys() + " ambiguous legacy codes need online lookup or refresh");
                catalogStatusLabel.setForeground(AppTheme.DANGER);
            }
        } else if (catalog.isCatalogAvailable()) {
            catalogStatusLabel.setText("Available on disk \u2014 not yet loaded into memory");
            catalogStatusLabel.setForeground(UIManager.getColor("Label.foreground"));
        } else {
            catalogStatusLabel.setText("Not downloaded");
            catalogStatusLabel.setForeground(AppTheme.DANGER);
        }

        if (catalog.isCatalogAvailable()) {
            long ageMs  = catalog.getCacheAgeMs();
            long days   = ageMs / 86_400_000L;
            long hours  = (ageMs % 86_400_000L) / 3_600_000L;
            if (days > 0) {
                catalogAgeLabel.setText(days + " day" + (days == 1 ? "" : "s") + " ago");
            } else {
                catalogAgeLabel.setText(hours + " hour" + (hours == 1 ? "" : "s") + " ago");
            }
            catalogAgeLabel.setForeground(days >= 7
                    ? new Color(0xD97706) : UIManager.getColor("Label.disabledForeground"));
        } else {
            catalogAgeLabel.setText("Never");
        }

        // Show "Load" button only when cache exists but is not in memory
        loadCatalogBtn.setVisible(catalog.isCatalogAvailable() && !catalog.isLoaded());
    }

    /** Downloads (or re-downloads) the Scryfall catalog in a background worker. */
    private void startCatalogDownload() {
        downloadCatalogBtn.setEnabled(false);
        loadCatalogBtn.setEnabled(false);
        catalogProgressBar.setIndeterminate(false);
        catalogProgressBar.setValue(0);
        catalogProgressBar.setVisible(true);
        catalogProgressLabel.setVisible(true);
        catalogProgressLabel.setText("Starting download\u2026");

        new javax.swing.SwingWorker<Void, String>() {
            @Override
            protected Void doInBackground() throws Exception {
                // Capture cancel state before entering anonymous inner class
                java.util.function.BooleanSupplier cancelCheck = this::isCancelled;
                ScryfallCatalogService.getInstance().downloadAndBuild(
                        new ScryfallCatalogService.DownloadProgress() {
                            @Override
                            public void onUpdate(int cardsProcessed, String phase) {
                                publish(cardsProcessed + "\t" + phase);
                            }
                            @Override
                            public boolean isCancelled() {
                                return cancelCheck.getAsBoolean();
                            }
                        });
                return null;
            }

            @Override
            protected void process(java.util.List<String> chunks) {
                String last = chunks.get(chunks.size() - 1);
                String[] parts = last.split("\t", 2);
                try {
                    int count = Integer.parseInt(parts[0]);
                    catalogProgressLabel.setText(parts.length > 1 ? parts[1] : " ");
                    // Show rough progress once card count is meaningful
                    if (count > 0 && !catalogProgressBar.isIndeterminate()) {
                        // Approx 300k total cards; clamp to 99 until done
                        int pct = Math.min(99, count * 100 / 300_000);
                        catalogProgressBar.setValue(pct);
                    }
                } catch (NumberFormatException ignored) {}
            }

            @Override
            protected void done() {
                catalogProgressBar.setValue(100);
                try {
                    get(); // re-throws any exception from doInBackground
                    catalogProgressLabel.setText("Catalog downloaded and ready.");
                    catalogProgressLabel.setForeground(AppTheme.SUCCESS);
                } catch (java.util.concurrent.CancellationException ignored) {
                    catalogProgressLabel.setText("Download cancelled.");
                    catalogProgressLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
                } catch (Exception ex) {
                    String msg = ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage();
                    catalogProgressLabel.setText("Error: " + msg);
                    catalogProgressLabel.setForeground(AppTheme.DANGER);
                }
                downloadCatalogBtn.setEnabled(true);
                loadCatalogBtn.setEnabled(true);
                refreshCatalogStatus();
            }
        }.execute();
    }

    /** Loads an existing catalog file from disk into memory in a background worker. */
    private void startCatalogLoad() {
        downloadCatalogBtn.setEnabled(false);
        loadCatalogBtn.setEnabled(false);
        catalogProgressBar.setIndeterminate(true);
        catalogProgressBar.setVisible(true);
        catalogProgressLabel.setVisible(true);
        catalogProgressLabel.setForeground(UIManager.getColor("Label.foreground"));
        catalogProgressLabel.setText("Loading catalog from disk\u2026");

        new javax.swing.SwingWorker<Integer, Void>() {
            @Override
            protected Integer doInBackground() throws Exception {
                return ScryfallCatalogService.getInstance().loadFromDisk();
            }
            @Override
            protected void done() {
                catalogProgressBar.setIndeterminate(false);
                catalogProgressBar.setValue(100);
                try {
                    int count = get();
                    catalogProgressLabel.setText("Loaded " + String.format("%,d", count) + " cards.");
                    catalogProgressLabel.setForeground(AppTheme.SUCCESS);
                } catch (Exception ex) {
                    String msg = ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage();
                    catalogProgressLabel.setText("Load failed: " + msg);
                    catalogProgressLabel.setForeground(AppTheme.DANGER);
                }
                downloadCatalogBtn.setEnabled(true);
                loadCatalogBtn.setEnabled(true);
                refreshCatalogStatus();
            }
        }.execute();
    }

    private JPanel createThemeSection() {
        JPanel section = AppTheme.surface(new BorderLayout(0, 22), 24);
        section.setMaximumSize(new Dimension(Integer.MAX_VALUE, 270));
        section.setPreferredSize(new Dimension(750, 270));
        JPanel heading = AppTheme.transparent(new BorderLayout(20, 0));
        JPanel copy = AppTheme.transparent(new GridLayout(3, 1, 0, 7));
        JLabel title = new JLabel("Make it your workspace"); title.setFont(AppTheme.FONT_HEADING.deriveFont(20f));
        copy.add(title);
        copy.add(AppTheme.mutedLabel("OCC Midnight pairs charcoal surfaces with subtle blue accents."));
        copy.add(AppTheme.mutedLabel("Choose a look that feels comfortable through a full day at the counter."));
        heading.add(copy, BorderLayout.CENTER);
        JPanel palette = AppTheme.transparent(new GridLayout(1, 4, 5, 0));
        for (int hex : new int[]{0x111720, 0x192230, 0x4266AE, 0x83A9F4}) {
            JPanel swatch = new JPanel(); swatch.setBackground(new Color(hex));
            swatch.setPreferredSize(new Dimension(22, 28)); palette.add(swatch);
        }
        JPanel colors = AppTheme.transparent(new com.cardpricer.gui.WrapLayout(FlowLayout.RIGHT, 0, 0)); colors.add(palette); heading.add(colors, BorderLayout.EAST);
        section.add(heading, BorderLayout.NORTH);
        JPanel selection = AppTheme.transparent(new BorderLayout(12, 8));
        JLabel label = AppTheme.mutedLabel("Application theme");
        themeCombo = new JComboBox<>(THEMES); label.setLabelFor(themeCombo);
        themeCombo.setSelectedItem(getSavedTheme());
        selection.add(label, BorderLayout.NORTH); selection.add(themeCombo, BorderLayout.CENTER);
        applyButton = AppTheme.primaryButton("Apply theme"); applyButton.addActionListener(e -> applyTheme());
        JPanel apply = AppTheme.transparent(new BorderLayout()); apply.add(applyButton, BorderLayout.SOUTH);
        selection.add(apply, BorderLayout.EAST);
        section.add(selection, BorderLayout.CENTER);
        section.add(AppTheme.mutedLabel("Applies to all open windows. Your choice is remembered for next time."), BorderLayout.SOUTH);
        return section;
    }

    private void applyTheme() {
        String selectedTheme = (String) themeCombo.getSelectedItem();

        try {
            // Save preference
            prefs.put(THEME_KEY, selectedTheme);

            // Apply theme immediately
            applyThemeByName(selectedTheme);

            // Update all open windows
            for (Window window : Window.getWindows()) {
                SwingUtilities.updateComponentTreeUI(window);
            }

            JOptionPane.showMessageDialog(
                    this,
                    "Theme applied successfully!",
                    "Theme Changed",
                    JOptionPane.INFORMATION_MESSAGE
            );
        } catch (Exception e) {
            JOptionPane.showMessageDialog(
                    this,
                    "Failed to apply theme: " + e.getMessage(),
                    "Error",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }

    /**
     * Returns the persisted theme display name, defaulting to OCC Midnight (also for a theme no longer offered).
     *
     * @return saved theme name
     */
    public static String getSavedTheme() {
        String saved = prefs.get(THEME_KEY, com.cardpricer.util.MidnightLaf.NAME);
        return THEME_REGISTRY.containsKey(saved) ? saved : com.cardpricer.util.MidnightLaf.NAME;
    }

    /**
     * Reads the saved theme preference and applies it immediately.
     * Intended to be called before the main frame is built so that the correct
     * Look-and-Feel is in place before any components are created.
     */
    public static void applySavedTheme() {
        String theme = getSavedTheme();
        if (!prefs.getBoolean("app.midnight.migrated", false)) {
            if ("FlatLaf Dark".equals(theme)) {
                theme = com.cardpricer.util.MidnightLaf.NAME;
                prefs.put(THEME_KEY, theme);
            }
            prefs.putBoolean("app.midnight.migrated", true);
        }
        applyThemeByName(theme);
    }

    /**
     * Applies a theme by name using {@link #THEME_REGISTRY}.
     * Falls back to OCC Midnight if the requested theme is not found or fails to load.
     *
     * @param themeName display name of the theme to apply
     */
    public static void applyThemeByName(String themeName) {
        ThemeApplier applier = THEME_REGISTRY.getOrDefault(themeName, com.cardpricer.util.MidnightLaf::setup);
        try {
            applier.apply();
        } catch (Exception e) {
            // Fallback to dark theme if the selected theme is not available
            LOG.log(System.Logger.Level.WARNING, "Failed to apply theme '" + themeName
                    + "' (IntelliJ themes require flatlaf-intellij-themes.jar in classpath)", e);
            com.cardpricer.util.MidnightLaf.setup();
        }
        AppTheme.applyFlatLafTweaks();
    }
}
