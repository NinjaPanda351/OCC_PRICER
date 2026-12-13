package com.cardpricer.service;

import com.cardpricer.model.Card;
import com.cardpricer.util.CardCodeParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class StarPrintingTest {
    private static Card card(String number, String finish) {
        Card card = new Card("Example", "10E", number);
        card.setFinishes(List.of(finish));
        if (finish.equals("foil")) card.setFoilPrice("3.00"); else card.setPrice("1.00");
        return card;
    }

    @Test
    void foilCodeFindsTheStarPrintingOnlyWhenThePlainCardHasNoFoil() {
        Card plain = card("100", "nonfoil"), star = card("100★", "foil");
        var foil = CardCodeParser.parse("10E 100f");
        assertSame(star, CardSearchService.preferStar(plain, foil, number -> star));
        assertSame(star, CardSearchService.preferStar(null, foil, number -> star));
        assertSame(plain, CardSearchService.preferStar(plain, CardCodeParser.parse("10E 100"), number -> star));

        Card unpricedFoil = card("100", "foil");
        unpricedFoil.setFoilPrice(null);
        assertSame(unpricedFoil, CardSearchService.preferStar(unpricedFoil, foil, number -> star));
    }

    @Test
    void tradeEntryLookupUsesTheSameRule() {
        Map<String, Card> cards = Map.of("100", card("100", "nonfoil"), "100★", card("100★", "foil"));
        CardRepository catalog = (set, number) -> Optional.ofNullable(cards.get(number)).map(Card::copy);
        // The plain lookup asks Scryfall for a missing foil price; answer from the same data.
        var api = new ScryfallApiService() {
            @Override public Card fetchCard(String set, String number) { return cards.get(number).copy(); }
        };
        var found = new CardSearchService(catalog, api).lookup(CardCodeParser.parse("10E 100f")).join();
        assertEquals("100★", found.getCollectorNumber());
    }
}
