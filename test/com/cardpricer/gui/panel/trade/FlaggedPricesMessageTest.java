package com.cardpricer.gui.panel.trade;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class FlaggedPricesMessageTest {
    @Test void aLongListStaysShortEnoughForTheButtonsToShow() throws Exception {
        var flags = new ArrayList<TradeFlags.Flag>();
        for (int i = 0; i < 200; i++) flags.add(new TradeFlags.Flag(i, "Card " + i, "Weak price: listed long ago"));
        SwingUtilities.invokeAndWait(() -> {
            int height = FlaggedPricesMessage.create(flags).getPreferredSize().height;
            assertTrue(height < FlaggedPricesMessage.MAX_LIST_HEIGHT + 80, "was " + height);
        });
    }
}
