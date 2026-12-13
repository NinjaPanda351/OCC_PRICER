package com.cardpricer.gui.panel;

import com.cardpricer.model.Card;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class UnpricedImportTest {
    @Test
    void unpricedCardIsAskedForAndOnlyAddedWithAPrice() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var panel = new TradePanel();
            try {
                panel.priceAsker = (card, finish) -> null;
                assertFalse(panel.addFetchedCard(new Card("Promo", "PEOE", "1"), "F", "PEOE"));
                assertFalse(panel.hasUnsavedCards());

                panel.priceAsker = (card, finish) -> new BigDecimal("4.00");
                assertTrue(panel.addFetchedCard(new Card("Promo", "PEOE", "1"), "F", "PEOE"));
                assertTrue(panel.hasUnsavedCards());
            } finally {
                panel.disposeResources();
            }
        });
    }
}
