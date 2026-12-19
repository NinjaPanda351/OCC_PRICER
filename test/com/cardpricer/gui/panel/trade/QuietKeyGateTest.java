package com.cardpricer.gui.panel.trade;

import org.junit.jupiter.api.Test;

import javax.swing.JTextField;
import java.awt.event.KeyEvent;

import static org.junit.jupiter.api.Assertions.*;

class QuietKeyGateTest {
    private final JTextField source = new JTextField();

    private KeyEvent event(int id, long when, int code, char typed) {
        return new KeyEvent(source, id, when, 0, code, typed);
    }
    private boolean press(QuietKeyGate gate, long when, int code) {
        return gate.dispatchKeyEvent(event(KeyEvent.KEY_PRESSED, when, code, KeyEvent.CHAR_UNDEFINED));
    }
    private boolean release(QuietKeyGate gate, long when, int code) {
        return gate.dispatchKeyEvent(event(KeyEvent.KEY_RELEASED, when, code, KeyEvent.CHAR_UNDEFINED));
    }
    private boolean type(QuietKeyGate gate, long when, char typed) {
        return gate.dispatchKeyEvent(event(KeyEvent.KEY_TYPED, when, KeyEvent.VK_UNDEFINED, typed));
    }

    @Test void typingIsSwallowedUntilThereIsAQuietPeriod() {
        var gate = new QuietKeyGate(1_000);
        assertTrue(release(gate, 1_010, KeyEvent.VK_ENTER), "the Enter that submitted the code");
        assertTrue(press(gate, 1_500, KeyEvent.VK_1));
        assertTrue(type(gate, 1_500, '1'));
        assertTrue(press(gate, 2_100, KeyEvent.VK_ENTER), "each press restarts the quiet period");
        assertTrue(press(gate, 2_799, KeyEvent.VK_ENTER));
        assertFalse(press(gate, 3_499, KeyEvent.VK_2));
        assertFalse(type(gate, 3_499, '2'));
        assertFalse(release(gate, 3_520, KeyEvent.VK_2));
        assertFalse(press(gate, 3_530, KeyEvent.VK_ENTER), "once armed it stays armed");
        assertFalse(release(gate, 3_540, KeyEvent.VK_ENTER));
    }

    @Test void aReleaseAfterASwallowedPressCannotActivateAButton() {
        var gate = new QuietKeyGate(1_000);
        assertTrue(press(gate, 1_100, KeyEvent.VK_SPACE));
        assertTrue(release(gate, 5_000, KeyEvent.VK_SPACE));
    }

    @Test void escapeAlwaysPassesAndDoesNotRestartTheWait() {
        var gate = new QuietKeyGate(1_000);
        assertFalse(press(gate, 1_100, KeyEvent.VK_ESCAPE));
        assertFalse(type(gate, 1_100, (char) KeyEvent.VK_ESCAPE));
        assertFalse(release(gate, 1_120, KeyEvent.VK_ESCAPE));
        assertFalse(press(gate, 1_700, KeyEvent.VK_ENTER));
    }

    @Test void theDialogResultIsReturnedWithOrWithoutAGate() {
        assertEquals("shown", QuietKeyGate.during(false, () -> "shown"));
        assertEquals("shown", QuietKeyGate.during(true, () -> "shown"));
    }
}
