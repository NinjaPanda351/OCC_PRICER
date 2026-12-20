package com.cardpricer.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cardpricer.gui.panel.TradePanel;
import com.cardpricer.util.AppTheme;
import com.cardpricer.util.MidnightLaf;
import java.awt.CardLayout;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ScreenNavigationTest {
    @Test void everyScreenOpensInItsOwnPlaceAndTheTradeScreenIsKept() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            MidnightLaf.setup();
            AppTheme.applyFlatLafTweaks();
            MainSwingApplication app = new MainSwingApplication();
            app.createWorkspace();
            JPanel content = (JPanel) get(app, "contentArea");
            assertTrue(content.getLayout() instanceof CardLayout);
            int slots = content.getComponentCount();
            Object trade = null;
            // Deliberately not sidebar order, and every screen is opened twice
            for (String screen : new String[] {"preferences", "trades", "bulk", "files", "inventory",
                    "home", "inventory", "files", "bulk", "preferences", "trades"}) {
                show(app, screen);
                JPanel visible = visible(content);
                if (!screen.equals("home")) {
                    String field = switch (screen) {
                        case "bulk" -> "bulkPricerPanel";
                        case "files" -> "fileManagerPanel";
                        case "trades" -> "tradePanel";
                        case "inventory" -> "inventoryPanel";
                        default -> "preferencesPanel";
                    };
                    assertNotNull(get(app, field), screen);
                    assertEquals(1, visible.getComponentCount(), screen);
                    assertSame(get(app, field), visible.getComponent(0), screen);
                }
                if (screen.equals("home")) assertNull(get(app, "bulkPricerPanel"), "idle screens are released");
                if (screen.equals("trades")) {
                    if (trade != null) assertSame(trade, get(app, "tradePanel"));
                    trade = get(app, "tradePanel");
                }
                assertEquals(slots, content.getComponentCount());
            }
            ((TradePanel) trade).disposeResources();
        });
    }

    private static JPanel visible(JPanel content) {
        for (var child : content.getComponents()) if (child.isVisible()) return (JPanel) child;
        throw new AssertionError("No visible screen");
    }

    private static Object get(MainSwingApplication app, String name) {
        try {
            Field field = MainSwingApplication.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(app);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void show(MainSwingApplication app, String screen) {
        try {
            Method method = MainSwingApplication.class.getDeclaredMethod("showScreen", String.class, String.class);
            method.setAccessible(true);
            method.invoke(app, screen, "Test");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(screen, e);
        }
    }
}
