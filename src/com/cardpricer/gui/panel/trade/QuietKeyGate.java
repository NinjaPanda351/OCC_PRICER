package com.cardpricer.gui.panel.trade;

import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Protects a dialog that appears on its own from keys meant for the code field: keys are swallowed until none has
 * been pressed for {@link #QUIET_MILLIS}. Escape always passes, and the mouse is not affected.
 */
public final class QuietKeyGate implements KeyEventDispatcher {
    public static final long QUIET_MILLIS = 700;
    private final Set<Integer> passed = new HashSet<>();
    private long armedAt;
    private boolean armed;
    private boolean typingPasses;

    /** @param openedAt when the dialog opened, on the clock of {@link KeyEvent#getWhen()} */
    QuietKeyGate(long openedAt) { armedAt = openedAt + QUIET_MILLIS; }

    /** @return {@code true} to swallow the event */
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.VK_ESCAPE || event.getKeyChar() == KeyEvent.VK_ESCAPE) return false;
        return switch (event.getID()) {
            case KeyEvent.KEY_PRESSED -> {
                armed |= event.getWhen() >= armedAt;
                typingPasses = armed;
                if (armed) passed.add(event.getKeyCode());
                else armedAt = Math.max(armedAt, event.getWhen() + QUIET_MILLIS);
                yield !armed;
            }
            // A release or character whose press was swallowed, or came before the dialog, is swallowed too.
            case KeyEvent.KEY_RELEASED -> !passed.remove(event.getKeyCode());
            default -> !typingPasses;
        };
    }

    /** Shows a modal dialog, behind a new gate if {@code guard}. */
    public static <T> T during(boolean guard, Supplier<T> dialog) {
        if (!guard) return dialog.get();
        var focus = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        var gate = new QuietKeyGate(System.currentTimeMillis());
        focus.addKeyEventDispatcher(gate);
        try { return dialog.get(); }
        finally { focus.removeKeyEventDispatcher(gate); }
    }
}
