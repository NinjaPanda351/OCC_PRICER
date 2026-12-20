package com.cardpricer.pricing;

import com.cardpricer.model.Card;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import static com.cardpricer.pricing.PriceEvidence.Level.*;
import static org.junit.jupiter.api.Assertions.*;

class PriceEvidenceTest {
    private static final Instant NOW = Instant.parse("2026-12-17T12:00:00Z");
    private static Card card(String price, String observed) {
        var card = new Card("Test", "TST", "1");
        card.setPrice(price); card.setFoilPrice("N/A"); card.setPriceObservedAt(observed); card.setRarity("rare");
        return card;
    }

    @Test void aFreshScryfallPriceIsHighConfidence() {
        var evidence = PriceEvidence.of(card("4.00", "2026-12-17T03:00:00+00:00"), "", false, NOW);
        assertEquals(HIGH, evidence.level());
        assertEquals("Scryfall (TCGplayer market)", evidence.source());
        assertFalse(evidence.warns());
    }

    @Test void oldUnknownAndExpensivePricesLoseConfidenceForAReason() {
        assertEquals(MEDIUM, PriceEvidence.of(card("4.00", "2026-12-13T00:00:00+00:00"), "", false, NOW).level());
        var stale = PriceEvidence.of(card("4.00", "2026-12-01T00:00:00+00:00"), "", false, NOW);
        assertEquals(LOW, stale.level());assertTrue(stale.warns());
        assertTrue(stale.notes().stream().anyMatch(n -> n.contains("16 days")));
        assertEquals(MEDIUM, PriceEvidence.of(card("4.00", "unknown"), "", false, NOW).level());
        assertEquals(MEDIUM, PriceEvidence.of(card("250.00", "2026-12-17T03:00:00+00:00"), "", false, NOW).level());
    }

    @Test void missingZeroedAndHandTypedPricesAreSaidPlainly() {
        assertEquals(NONE, PriceEvidence.of(card("4.00", "2026-12-17T03:00:00+00:00"), "F", false, NOW).level());
        var lair = new Card("Lair", "SLD", "1");lair.setFoilPrice("0.00");lair.setPriceObservedAt("2026-12-17T03:00:00+00:00");
        assertEquals(LOW, PriceEvidence.of(lair, "F", false, NOW).level());
        var typed = PriceEvidence.of(card("4.00", "unknown"), "", true, NOW);
        assertEquals(MEDIUM, typed.level());assertEquals("Typed by hand", typed.source());
    }

    @Test void cardKingdomPricesAreLabelledAndCapped() {
        var card = card("4.00", "2026-12-17T03:00:00+00:00");card.markCardKingdomPrice("N");
        var evidence = PriceEvidence.of(card, "", false, NOW);
        assertEquals(MEDIUM, evidence.level());assertEquals("Card Kingdom retail", evidence.source());
    }
}
