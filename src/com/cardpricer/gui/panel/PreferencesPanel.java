package com.cardpricer.gui.panel;

import com.cardpricer.gui.HelpButton;
import com.cardpricer.gui.ShortcutHelpDialog;
import com.cardpricer.gui.panel.preferences.AppearanceTab;
import com.cardpricer.gui.panel.preferences.BuyRatesTab;
import com.cardpricer.gui.panel.preferences.CatalogTab;
import com.cardpricer.gui.panel.preferences.NetworkTab;
import com.cardpricer.gui.panel.preferences.ThemeSettings;
import com.cardpricer.service.AppSettings;
import com.cardpricer.util.AppTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.util.Map;

/**
 * Panel for application preferences and settings.
 */
public final class PreferencesPanel extends JPanel {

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

    static final Map<String, ThemeSettings.ThemeApplier> THEME_REGISTRY = ThemeSettings.registry();

    com.cardpricer.gui.BackgroundOperation.Runner background=com.cardpricer.gui.BackgroundOperation::run;
    // Tabs read the runner on each use, so replacing it above takes effect.
    private final BuyRatesTab buyRates = new BuyRatesTab(() -> this,
            (owner, title, operation, completed) -> background.run(owner, title, operation, completed));

    /** Constructs the preferences panel and initialises the Appearance and Network tabs. */
    public PreferencesPanel() {
        setLayout(new BorderLayout(15, 15));
        setBorder(new EmptyBorder(16, 20, 14, 20));

        add(createTopPanel(), BorderLayout.NORTH);
        add(createTabbedSettings(), BorderLayout.CENTER);
    }

    @Override public void addNotify() {
        super.addNotify();
        buyRates.startSync();
    }

    @Override public void removeNotify() {
        buyRates.stopSync();
        super.removeNotify();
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
        tabs.addTab("Appearance",   com.cardpricer.gui.ScrollablePage.wrap(new AppearanceTab(() -> this).create()));
        tabs.addTab("Network",      com.cardpricer.gui.ScrollablePage.wrap(new NetworkTab(() -> this, buyRates::requestRatesSync).create()));
        tabs.addTab("Buy Rates",    com.cardpricer.gui.ScrollablePage.wrap(buyRates.create()));
        tabs.addTab("POS Profile",  com.cardpricer.gui.ScrollablePage.wrap(new PosProfilePanel()));
        tabs.addTab("Card Catalog", com.cardpricer.gui.ScrollablePage.wrap(new CatalogTab().create()));
        return tabs;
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

    /** Parses off the EDT, then asks how to import the rows. */
    void importBountyCsv(File file) {
        buyRates.importBountyCsv(file);
    }

    /** Captures the bounty table on the EDT, then writes the file off it. */
    void exportBountiesCsv(File file) {
        buyRates.exportBountiesCsv(file);
    }

    /** @see ThemeSettings#getSavedTheme() */
    public static String getSavedTheme() {
        return ThemeSettings.getSavedTheme();
    }

    /** @see ThemeSettings#applySavedTheme() */
    public static void applySavedTheme() {
        ThemeSettings.applySavedTheme();
    }

    /** @see ThemeSettings#applyThemeByName(String) */
    public static void applyThemeByName(String themeName) {
        ThemeSettings.applyThemeByName(themeName);
    }
}
