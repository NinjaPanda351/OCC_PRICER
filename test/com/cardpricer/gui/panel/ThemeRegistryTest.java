package com.cardpricer.gui.panel;

import com.cardpricer.util.MidnightLaf;
import com.formdev.flatlaf.FlatLaf;
import org.junit.jupiter.api.Test;

import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.*;

class ThemeRegistryTest {
    @Test void everyListedThemeLoadsItsOwnLookAndFeel() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            LookAndFeel before = UIManager.getLookAndFeel();
            try {
                var seen = new java.util.HashSet<String>();
                for (var theme : PreferencesPanel.THEME_REGISTRY.entrySet()) {
                    assertDoesNotThrow(() -> theme.getValue().apply(), theme.getKey());
                    assertInstanceOf(FlatLaf.class, UIManager.getLookAndFeel(), theme.getKey());
                    assertTrue(seen.add(UIManager.getLookAndFeel().getClass().getName()), theme.getKey() + " did not load");
                }
            } finally {
                assertDoesNotThrow(() -> UIManager.setLookAndFeel(before));
            }
        });
    }

    @Test void aSavedThemeThatNoLongerExistsFallsBackToTheDefault() {
        var prefs = Preferences.userNodeForPackage(PreferencesPanel.class);
        String previous = prefs.get("app.theme", null);
        try {
            for (String removed : new String[]{"Gruvbox Dark Medium", "Gruvbox Dark Soft"}) {
                prefs.put("app.theme", removed);
                assertEquals(MidnightLaf.NAME, PreferencesPanel.getSavedTheme());
            }
            prefs.put("app.theme", "Gruvbox Dark Hard");
            assertEquals("Gruvbox Dark Hard", PreferencesPanel.getSavedTheme());
        } finally {
            if (previous == null) prefs.remove("app.theme"); else prefs.put("app.theme", previous);
        }
    }
}
