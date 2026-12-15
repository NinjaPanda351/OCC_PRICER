package com.cardpricer.gui;

import javax.swing.*;
import java.awt.*;
import java.awt.event.AWTEventListener;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;

/**
 * Makes Escape cancel every dialog, prompt and pop-up window the way it does on the card search screen.
 * A dialog that already handles Escape itself is left alone, so editing a table cell or closing a combo box
 * popup still takes Escape first.
 */
public final class EscapeClosesDialogs {
    private static final KeyStroke ESCAPE = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
    private static boolean installed;

    private EscapeClosesDialogs() {}

    public static synchronized void install() {
        if (installed || GraphicsEnvironment.isHeadless()) return;
        installed = true;
        AWTEventListener listener = event -> {
            if (event.getID() == WindowEvent.WINDOW_OPENED && event.getSource() instanceof JDialog dialog) bind(dialog);
        };
        Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.WINDOW_EVENT_MASK);
    }

    static void bind(JDialog dialog) {
        JRootPane root = dialog.getRootPane();
        if (root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(ESCAPE) != null) return;
        root.registerKeyboardAction(e -> dialog.dispose(), ESCAPE, JComponent.WHEN_IN_FOCUSED_WINDOW);
    }
}
