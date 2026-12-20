package com.cardpricer.gui.panel.trade;

import com.cardpricer.model.Card;
import com.cardpricer.util.CardCodeParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PriceInputMessageTest {
    private final Card card = new Card("Sol Ring", "CMM", "100");

    @Test void anUnknownCodeIsNamed() {
        assertEquals("Card tdm 3 not found in Scryfall.\nEnter manual price:",
                PriceInputDialog.notFoundMessage(CardCodeParser.parse("TDM 3")));
    }

    @Test void theMissingFinishIsNamed() {
        String[][] finishes = {{"", "normal"}, {"F", "foil"}, {"E", "etched"}, {"S", "surge foil"}};
        for (String[] finish : finishes) {
            assertEquals("Card 'Sol Ring' has no " + finish[1] + " price listed.\nEnter manual price:<br>hint",
                    PriceInputDialog.unlistedPriceMessage(card, finish[0], "hint"));
        }
        assertEquals("Sol Ring (etched, CMM 100)\nNo price is listed.\nhint\nEnter price, or Cancel to leave this card out:",
                PriceInputDialog.neededPriceMessage(card, "E", "hint"));
    }
}
