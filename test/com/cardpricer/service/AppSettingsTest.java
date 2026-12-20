package com.cardpricer.service;

import com.cardpricer.gui.panel.PreferencesPanel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.*;

/** Existing installations keep their settings only while this node and these keys stay put. */
class AppSettingsTest {
    private final Preferences stored = Preferences.userNodeForPackage(PreferencesPanel.class);
    private String previous;

    @BeforeEach
    void remember() {
        previous = stored.get("shared.trades.folder", null);
        stored.remove("shared.trades.folder");
    }

    @AfterEach
    void restore() {
        if (previous == null) stored.remove("shared.trades.folder");
        else stored.put("shared.trades.folder", previous);
    }

    @Test
    void usesTheNodeAndKeyOfExistingInstallations() {
        assertEquals("/com/cardpricer/gui/panel", AppSettings.NODE);
        assertEquals("/com/cardpricer/gui/panel", stored.absolutePath());
        assertEquals("shared.trades.folder", AppSettings.SHARED_TRADES_FOLDER_KEY);
        assertEquals("buy.rate.rules", AppSettings.LEGACY_BUY_RATE_RULES_KEY);
        assertEquals("buy.rate.bounties", AppSettings.LEGACY_BUY_RATE_BOUNTIES_KEY);
    }

    @Test
    void readsAndWritesWhatThePreferencesScreenStored() {
        assertEquals("", AppSettings.sharedTradesFolder());

        stored.put("shared.trades.folder", "/shared/before-upgrade");
        assertEquals("/shared/before-upgrade", AppSettings.sharedTradesFolder());
        assertEquals("/shared/before-upgrade", PreferencesPanel.getSharedTradesFolder());

        AppSettings.setSharedTradesFolder("/shared/after-upgrade");
        assertEquals("/shared/after-upgrade", stored.get("shared.trades.folder", ""));
    }
}
