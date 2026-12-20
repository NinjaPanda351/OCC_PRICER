package com.cardpricer.gui.panel;

import com.cardpricer.model.BountyCard;
import com.cardpricer.model.BuyRateRule;
import com.cardpricer.pricing.BuyRateService;
import com.cardpricer.util.AppDataDirectory;
import com.cardpricer.util.MidnightLaf;
import com.formdev.flatlaf.FlatLightLaf;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.*;

/** What the preference controls save. Controls are found on screen, not through private fields. */
class PreferencesPanelBehaviorTest {
    private static final String[] KEYS = {"app.theme", "app.midnight.migrated", "shared.trades.folder", "askBeforeSavingFlagged"};

    @TempDir Path temp;
    private final Preferences stored = Preferences.userRoot().node("/com/cardpricer/gui/panel");
    private final String[] previous = new String[KEYS.length];
    private final Path rates = AppDataDirectory.config().toPath().resolve("buy_rates_local.json");
    private byte[] previousRates;
    private final List<Runnable[]> jobs = new ArrayList<>();

    @BeforeEach void isolate() throws IOException {
        for (int i = 0; i < KEYS.length; i++) { previous[i] = stored.get(KEYS[i], null); stored.remove(KEYS[i]); }
        previousRates = Files.exists(rates) ? Files.readAllBytes(rates) : null;
    }

    @AfterEach void restore() throws IOException {
        for (int i = 0; i < KEYS.length; i++) {
            if (previous[i] == null) stored.remove(KEYS[i]); else stored.put(KEYS[i], previous[i]);
        }
        BuyRateService service = new BuyRateService(rates);
        service.saveRules(List.of(rule("0", "0.50", "0.40")));
        service.saveBounties(List.of());
        if (previousRates == null) Files.delete(rates); else Files.write(rates, previousRates);
    }

    @Test void rulePercentagesAreSavedAsFractions() throws Exception {
        PreferencesPanel panel = panel();
        SwingUtilities.invokeAndWait(() -> {
            DefaultTableModel rules = table(panel, "Min Price ($)");
            rules.setRowCount(0);
            rules.addRow(new String[]{"0", "55", "45"});
            rules.addRow(new String[]{" 10 ", " 62.5 ", "50"});
            button(panel, "Save Rules").doClick();
        });
        finishOnlyJob();
        List<BuyRateRule> saved = new BuyRateService(rates).getRules();
        assertEquals(2, saved.size());
        assertRates(saved.get(0).creditRate, saved.get(0).checkRate, "0.55", "0.45");
        assertRates(saved.get(1).creditRate, saved.get(1).checkRate, "0.625", "0.50");
        assertEquals(0, saved.get(1).thresholdMin.compareTo(new BigDecimal("10")));
        SwingUtilities.invokeAndWait(() -> assertNotNull(label(panel, "Rules saved on this computer.")));
    }

    @Test void bountyPercentagesAreSavedAsFractionsAndShownAsPercentages() throws Exception {
        PreferencesPanel panel = panel();
        SwingUtilities.invokeAndWait(() -> {
            DefaultTableModel bounties = table(panel, "Card Name");
            bounties.setRowCount(0);
            bounties.addRow(new String[]{" Black Lotus ", "80", "62.5"});
            button(panel, "Save Bounties").doClick();
        });
        finishOnlyJob();
        List<BountyCard> saved = new BuyRateService(rates).getBounties();
        assertEquals(1, saved.size());
        assertEquals("Black Lotus", saved.getFirst().cardName);
        assertRates(saved.getFirst().creditRate, saved.getFirst().checkRate, "0.80", "0.625");
        SwingUtilities.invokeAndWait(() -> {
            assertRow(table(panel, "Card Name"), "Black Lotus", "80", "62.5");
            assertNotNull(label(panel, "Bounties saved on this computer."));
        });
    }

    @Test void savedRatesAreShownAsWholePercentages() throws Exception {
        BuyRateService service = new BuyRateService(rates);
        service.saveRules(List.of(rule("0", "0.625", "0.40")));
        service.saveBounties(List.of(new BountyCard("Sol Ring", new BigDecimal("1.00"), new BigDecimal("0.705"))));
        PreferencesPanel panel = panel();
        SwingUtilities.invokeAndWait(() -> {
            assertRow(table(panel, "Min Price ($)"), "0", "62.5", "40");
            assertRow(table(panel, "Card Name"), "Sol Ring", "100", "70.5");
        });
    }

    @Test void anUnreadableRateIsReportedAndNothingIsSaved() throws Exception {
        PreferencesPanel panel = panel();
        SwingUtilities.invokeAndWait(() -> {
            table(panel, "Min Price ($)").setValueAt("abc", 0, 1);
            assertThrows(HeadlessException.class, () -> button(panel, "Save Rules").doClick());
        });
        assertTrue(jobs.isEmpty());
    }

    @Test void networkSettingsKeepTheirStoredKeys() throws Exception {
        // A path under a regular file cannot be created, so the rate sync that follows writes nothing.
        String folder = Files.writeString(temp.resolve("not-a-folder"), "x").resolve("trades").toString();
        PreferencesPanel panel = panel();
        SwingUtilities.invokeAndWait(() -> {
            JTextField field = find(panel, JTextField.class, f -> "e.g. \\\\PC-NAME\\Trades".equals(f.getToolTipText()));
            field.setText("  " + folder + "  ");
            // The confirmation dialog cannot open headless; the value is saved before it.
            assertThrows(HeadlessException.class, () -> button(panel, "Save").doClick());
            assertEquals(folder, stored.get("shared.trades.folder", null));
            assertEquals(folder, PreferencesPanel.getSharedTradesFolder());

            assertTrue(PreferencesPanel.askBeforeSavingFlagged());
            button(panel, "Ask before saving trades with flagged prices").doClick();
            assertEquals("false", stored.get("askBeforeSavingFlagged", null));
            assertFalse(PreferencesPanel.askBeforeSavingFlagged());
        });
    }

    @Test void applyingAThemeSavesItUnderTheSameKey() throws Exception {
        PreferencesPanel panel = panel();
        SwingUtilities.invokeAndWait(() -> {
            LookAndFeel before = UIManager.getLookAndFeel();
            try {
                @SuppressWarnings("unchecked")
                JComboBox<String> themes = find(panel, JComboBox.class,
                        c -> c.getItemCount() > 0 && MidnightLaf.NAME.equals(c.getItemAt(0)));
                themes.setSelectedItem("FlatLaf Light");
                assertThrows(HeadlessException.class, () -> button(panel, "Apply theme").doClick());
                assertEquals("FlatLaf Light", stored.get("app.theme", null));
                assertInstanceOf(FlatLightLaf.class, UIManager.getLookAndFeel());
            } finally {
                assertDoesNotThrow(() -> UIManager.setLookAndFeel(before));
            }
        });
    }

    @Test void theOldDefaultDarkThemeMovesToMidnightOnce() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            LookAndFeel before = UIManager.getLookAndFeel();
            try {
                stored.put("app.theme", "FlatLaf Dark");
                PreferencesPanel.applySavedTheme();
                assertEquals(MidnightLaf.NAME, stored.get("app.theme", null));
                assertEquals("true", stored.get("app.midnight.migrated", null));
                stored.put("app.theme", "FlatLaf Dark");
                PreferencesPanel.applySavedTheme();
                assertEquals("FlatLaf Dark", stored.get("app.theme", null));
            } finally {
                assertDoesNotThrow(() -> UIManager.setLookAndFeel(before));
            }
        });
    }

    private PreferencesPanel panel() throws Exception {
        PreferencesPanel[] holder = new PreferencesPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            holder[0] = new PreferencesPanel();
            holder[0].background = (owner, title, operation, completed) -> jobs.add(new Runnable[]{operation, completed});
        });
        return holder[0];
    }

    private void finishOnlyJob() throws Exception {
        assertEquals(1, jobs.size(), "Saving must go through the background runner");
        Runnable[] job = jobs.removeFirst();
        job[0].run();
        SwingUtilities.invokeAndWait(job[1]);
    }

    private static BuyRateRule rule(String min, String credit, String check) {
        return new BuyRateRule(new BigDecimal(min), new BigDecimal(credit), new BigDecimal(check));
    }

    private static void assertRates(BigDecimal credit, BigDecimal check, String expectedCredit, String expectedCheck) {
        assertEquals(0, credit.compareTo(new BigDecimal(expectedCredit)), "credit " + credit);
        assertEquals(0, check.compareTo(new BigDecimal(expectedCheck)), "check " + check);
    }

    private static void assertRow(DefaultTableModel model, String... cells) {
        assertEquals(1, model.getRowCount());
        for (int i = 0; i < cells.length; i++) assertEquals(cells[i], model.getValueAt(0, i));
    }

    private static DefaultTableModel table(Container root, String firstColumn) {
        return (DefaultTableModel) find(root, JTable.class, t -> firstColumn.equals(t.getColumnName(0))).getModel();
    }

    private static AbstractButton button(Container root, String text) {
        return find(root, AbstractButton.class, b -> text.equals(b.getText()));
    }

    private static JLabel label(Container root, String text) {
        return find(root, JLabel.class, l -> text.equals(l.getText()));
    }

    private static <T extends Component> T find(Container root, Class<T> type, Predicate<T> wanted) {
        T found = search(root, type, wanted);
        assertNotNull(found, "No matching " + type.getSimpleName());
        return found;
    }

    private static <T extends Component> T search(Container root, Class<T> type, Predicate<T> wanted) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child) && wanted.test(type.cast(child))) return type.cast(child);
            if (child instanceof Container nested) {
                T found = search(nested, type, wanted);
                if (found != null) return found;
            }
        }
        return null;
    }
}
