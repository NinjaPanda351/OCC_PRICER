package com.cardpricer.service;

import com.cardpricer.model.Card;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static com.cardpricer.service.PriceEvidence.Level.*;
import static org.junit.jupiter.api.Assertions.*;

class PriceEvidenceBoundaryTest {
    private static final Instant NOW = Instant.parse("2026-06-20T12:00:00Z");

    private static Card card(String price) {
        var card = new Card("Synthetic", "TST", "1");
        card.setPrice(price);
        card.setPriceObservedAt("2026-06-20T06:00:00+00:00");
        return card;
    }
    private static PriceEvidence normal(Card card) { return PriceEvidence.of(card, "", false, NOW); }
    private static boolean says(PriceEvidence evidence, String text) {
        return evidence.notes().stream().anyMatch(note -> note.contains(text));
    }

    @ParameterizedTest
    @CsvSource({
            "2026-06-20T06:00:00Z, HIGH, Price is from today.",
            "2026-06-19T12:00:00Z, HIGH, Price is 1 day old.",
            "2026-06-17T12:00:01Z, HIGH, Price is 2 days old.",
            "2026-06-17T12:00:00Z, MEDIUM, Price is 3 days old.",
            "2026-06-13T12:00:00Z, MEDIUM, Price is 7 days old.",
            "2026-06-12T12:00:00Z, LOW, Price is 8 days old.",
            "2027-01-01T00:00:00Z, HIGH, Price is from today.",
    })
    void ageThresholdsCountWholeDays(String observed, PriceEvidence.Level level, String note) {
        var card = card("4.00");
        card.setPriceObservedAt(observed);
        var evidence = normal(card);
        assertEquals(level, evidence.level());
        assertTrue(says(evidence, note), evidence.notes().toString());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "unknown", "yesterday", "2026-06-20"})
    void anUnreadableDateIsUnknownAndOnlyMedium(String observed) {
        var card = card("4.00");
        card.setPriceObservedAt(observed);
        var evidence = normal(card);
        assertEquals(MEDIUM, evidence.level());
        assertTrue(says(evidence, "date of this price is unknown"));
    }

    @ParameterizedTest
    @CsvSource({
            "0.24, false, HIGH, Bulk-level",
            "0.25, false, HIGH, from today",
            "19.99, true, HIGH, from today",
            "20.00, true, MEDIUM, Reserved List",
            "20.00, false, HIGH, from today",
            "99.99, false, HIGH, from today",
            "100.00, false, MEDIUM, High value",
            "100.00, true, MEDIUM, High value",
    })
    void valueThresholds(String price, boolean reserved, PriceEvidence.Level level, String note) {
        var card = card(price);
        card.setReserved(reserved);
        var evidence = normal(card);
        assertEquals(level, evidence.level());
        assertTrue(says(evidence, note), evidence.notes().toString());
    }

    /** Current behavior, reported: a $0.00 price is rated High, though pricing treats zero as "not priced yet". */
    @Test void aZeroPriceOutsideSecretLairIsRatedHigh() {
        var evidence = normal(card("0.00"));
        assertEquals(HIGH, evidence.level());
        assertFalse(evidence.warns());
    }

    @ParameterizedTest
    @CsvSource({"F", "f", "S", "E"})
    void aFinishWithoutItsOwnPriceHasNoneEvenIfNormalDoes(String finish) {
        var evidence = PriceEvidence.of(card("4.00"), finish, false, NOW);
        assertEquals(NONE, evidence.level());
        assertEquals("None", evidence.source());
        assertTrue(evidence.warns());
        assertEquals("Price confidence: No price", evidence.summary());
    }

    @Test void eachFinishReadsItsOwnPrice() {
        var card = card("1.00");
        card.setFoilPrice("150.00");
        card.setEtchedPrice("0.10");
        assertTrue(says(PriceEvidence.of(card, "F", false, NOW), "High value"));
        assertTrue(says(PriceEvidence.of(card, "s", false, NOW), "High value"));
        assertTrue(says(PriceEvidence.of(card, "E", false, NOW), "Bulk-level"));
        assertEquals(HIGH, PriceEvidence.of(card, null, false, NOW).level());
    }

    @Test void aHandTypedPriceWinsOverAMissingOne() {
        var evidence = PriceEvidence.of(card("N/A"), "", true, NOW);
        assertEquals(MEDIUM, evidence.level());
        assertFalse(evidence.warns());
    }

    @ParameterizedTest
    @CsvSource({"F", "S", "E"})
    void anUnsetSecretLairFoilMustBeLookedUp(String finish) {
        var card = new Card("Synthetic", "SLD", "1");
        card.setFoilPrice("0.00");
        card.setEtchedPrice("0.00");
        var evidence = PriceEvidence.of(card, finish, false, NOW);
        assertEquals(LOW, evidence.level());
        assertTrue(says(evidence, "Look it up"));
    }

    @Test void aFinishThePrintingDoesNotComeInIsLow() {
        var card = card("4.00");
        card.setFinishes(List.of("foil"));
        var evidence = normal(card);
        assertEquals(LOW, evidence.level());
        assertTrue(says(evidence, "not listed"));
        card.setFinishes(List.of("nonfoil"));
        assertEquals(HIGH, normal(card).level());
    }

    @Test void aLaterCapNeverRaisesAnEarlierLowerOne() {
        var card = card("500.00");
        card.setPriceObservedAt("2026-01-01T00:00:00Z");
        card.markCardKingdomPrice("N");
        var evidence = normal(card);
        assertEquals(LOW, evidence.level());
        assertEquals("Price confidence: Low — Card Kingdom retail", evidence.summary());
    }

    @Test void notesAreCopiedAndEscapedInHtml() {
        var notes = new ArrayList<>(List.of("a < b & c"));
        var evidence = new PriceEvidence(HIGH, "Test", notes);
        notes.clear();
        assertEquals("<b>Price confidence: High — Test</b><br>• a &lt; b &amp; c", evidence.html());
        assertThrows(UnsupportedOperationException.class, () -> evidence.notes().clear());
    }

    @Test void theClockFreeOverloadJudgesAgainstTheCurrentTime() {
        var card = card("4.00");
        card.setPriceObservedAt("2000-01-01T00:00:00Z");
        assertEquals(LOW, PriceEvidence.of(card, "", false).level());
    }
}
