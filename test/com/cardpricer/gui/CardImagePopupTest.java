package com.cardpricer.gui;

import org.junit.jupiter.api.Test;

import javax.swing.JPanel;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;

import static org.junit.jupiter.api.Assertions.*;

class CardImagePopupTest {
    @Test
    void keysAndClicksCloseThePreviewButPointerMovementDoesNot() {
        var source = new JPanel();
        assertTrue(CardImagePopup.dismisses(new KeyEvent(source, KeyEvent.KEY_PRESSED, 0,
                InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_F, KeyEvent.CHAR_UNDEFINED)));
        assertTrue(CardImagePopup.dismisses(new MouseEvent(source, MouseEvent.MOUSE_PRESSED, 0, 0, 1, 1, 1, false)));
        assertFalse(CardImagePopup.dismisses(new MouseEvent(source, MouseEvent.MOUSE_ENTERED, 0, 0, 1, 1, 0, false)));
    }
}
