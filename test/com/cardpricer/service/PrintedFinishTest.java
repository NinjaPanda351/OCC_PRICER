package com.cardpricer.service;

import com.cardpricer.model.Card;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PrintedFinishTest {
    private static String printed(String typed,String... finishes) {
        var card=new Card("Test","SLD","60");card.setFinishes(List.of(finishes));
        return CardSearchService.printedFinish(card,typed);
    }
    @Test void aPrintingWithoutNonfoilIsNeverEnteredAsNonfoil() {
        assertEquals("F",printed("","foil"));
        assertEquals("E",printed("","etched"));
        assertEquals("F",printed("","foil","etched"));
        assertEquals("",printed("","nonfoil","foil"));
        assertEquals("",printed(""));
        assertEquals("S",printed("S","foil"));
    }
}
