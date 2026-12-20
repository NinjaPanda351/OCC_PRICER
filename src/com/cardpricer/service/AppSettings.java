package com.cardpricer.service;

import java.util.prefs.Preferences;

/**
 * Settings shared between services and screens.
 *
 * <p>The node is the one {@code Preferences.userNodeForPackage(PreferencesPanel.class)} resolves to.
 * Existing installations store their settings there, so the path and keys must not change.
 */
public final class AppSettings {
    private AppSettings() {}

    static final String NODE = "/com/cardpricer/gui/panel";
    static final String SHARED_TRADES_FOLDER_KEY = "shared.trades.folder";
    static final String LEGACY_BUY_RATE_RULES_KEY = "buy.rate.rules";
    static final String LEGACY_BUY_RATE_BOUNTIES_KEY = "buy.rate.bounties";

    private static Preferences preferences() { return Preferences.userRoot().node(NODE); }

    /** The configured Shared Trades Folder, or an empty string if not set. */
    public static String sharedTradesFolder() { return preferences().get(SHARED_TRADES_FOLDER_KEY, ""); }

    public static void setSharedTradesFolder(String path) { preferences().put(SHARED_TRADES_FOLDER_KEY, path); }

    /** Buy rates saved by versions that kept them in preferences; read once to migrate them. */
    public static String legacyBuyRateRules() { return preferences().get(LEGACY_BUY_RATE_RULES_KEY, ""); }

    public static String legacyBuyRateBounties() { return preferences().get(LEGACY_BUY_RATE_BOUNTIES_KEY, "[]"); }
}
