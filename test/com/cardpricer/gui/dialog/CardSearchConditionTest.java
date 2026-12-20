package com.cardpricer.gui.dialog;

import com.cardpricer.model.Card;
import com.cardpricer.pricing.ConditionPricing;
import com.cardpricer.pricing.PricingService;
import com.cardpricer.pricing.TcgConditionPrices;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CardSearchConditionTest {
    private final ConditionPricing percentages = new ConditionPricing(new PricingService(), TcgConditionPrices.shared(), () -> false);

    @Test void readsAConditionTypedAfterTheSearch() {
        assertArrayEquals(new String[]{"tdm 1", "LP"}, CardSearchDialog.splitCondition("tdm 1 lp"));
        assertArrayEquals(new String[]{"tdm ugin", "MP"}, CardSearchDialog.splitCondition(" tdm ugin MP "));
        assertArrayEquals(new String[]{"mp", "NM"}, CardSearchDialog.splitCondition("mp"));
        assertArrayEquals(new String[]{"help", "NM"}, CardSearchDialog.splitCondition("help"));
    }

    @Test void resultPricesFollowTheCondition() {
        Card card = new Card("Card", "TST", "1");
        card.setRarity("rare");
        card.setPrice("10.00");
        card.setFoilPrice("20.00");
        assertEquals("$10.00  |  Foil $20.00", CardResultsView.prices(card, "NM", percentages));
        String played = CardResultsView.prices(card, "LP", percentages);
        var value = percentages.quote(card, "", "LP", card.getPriceAsBigDecimal()).value();
        assertTrue(played.startsWith("LP $" + String.format(java.util.Locale.ROOT, "%.2f", value) + "  |  Foil $"), played);
    }

    @Test void showsTheChosenConditionAndFinish() {
        Card card = new Card("Card", "TST", "1");
        card.setRarity("rare");
        card.setEtchedPrice("10.00");
        card.setFinishes(List.of("etched"));
        var expected = percentages.quote(card, "E", "LP", card.getEtchedPriceAsBigDecimal()).value();
        String shown = CardSearchDialog.conditionPrice(card, "", "LP", percentages);
        assertTrue(shown.startsWith("LP etched: $" + String.format(java.util.Locale.ROOT, "%.2f", expected)), shown);
        assertEquals("LP foil: no price listed", CardSearchDialog.conditionPrice(card, "F", "LP", percentages));
    }
}
