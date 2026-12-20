package com.cardpricer.build;

import com.cardpricer.gui.MainSwingApplication;
import com.cardpricer.gui.dialog.CardSearchDialog;
import com.cardpricer.gui.panel.PreferencesPanel;
import com.cardpricer.service.AppSettings;
import com.cardpricer.pricing.ConditionPricing;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Installed copies keep their settings under these node paths and keys, so neither may change when
 * classes move between packages.
 */
class PreferenceNodesTest {
    @Test
    void packageDerivedNodesKeepTheirPaths() {
        assertEquals("/com/cardpricer/gui", Preferences.userNodeForPackage(MainSwingApplication.class).absolutePath());
        assertEquals("/com/cardpricer/gui/panel", Preferences.userNodeForPackage(PreferencesPanel.class).absolutePath());
        assertEquals("/com/cardpricer/gui/dialog", Preferences.userNodeForPackage(CardSearchDialog.class).absolutePath());
    }

    @Test
    void conditionPricingStaysInTheServiceNode() {
        Preferences node = Preferences.userRoot().node("/com/cardpricer/service");
        String key = "conditionPrices.tcgplayer";
        String before = node.get(key, null);
        try {
            assertEquals(key, ConditionPricing.PREFERENCE);
            node.putBoolean(key, false);
            assertFalse(ConditionPricing.enabledInSettings());
            ConditionPricing.setEnabledInSettings(true);
            assertEquals("true", node.get(key, null));
        } finally {
            if (before == null) node.remove(key); else node.put(key, before);
        }
    }

    @Test
    void sharedTradesFolderStaysInThePanelNode() {
        Preferences node = Preferences.userRoot().node("/com/cardpricer/gui/panel");
        String key = "shared.trades.folder";
        String before = node.get(key, null);
        try {
            AppSettings.setSharedTradesFolder("synthetic-folder");
            assertEquals("synthetic-folder", node.get(key, null));
            assertEquals("synthetic-folder", AppSettings.sharedTradesFolder());
        } finally {
            if (before == null) node.remove(key); else node.put(key, before);
        }
    }

    /** A class-derived lookup outside the gui would move its node along with the class. */
    @Test
    void onlyGuiClassesDeriveNodesFromTheirPackage() throws IOException {
        var lookup = Pattern.compile("(?:user|system)NodeForPackage\\(\\s*([\\w.]+)\\.class");
        Set<String> found = new TreeSet<>();
        try (var files = Files.walk(Path.of("src", "com", "cardpricer"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                var matcher = lookup.matcher(Files.readString(file));
                while (matcher.find()) found.add(matcher.group(1));
            }
        }
        assertEquals(Set.of("CardSearchDialog", "MainSwingApplication", "PreferencesPanel"), found);
    }
}
