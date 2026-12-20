package com.cardpricer.pricing;

import com.cardpricer.model.Card;
import com.cardpricer.util.SecretLair;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * How far a card's price can be trusted and why: where it came from, how old it is, and anything unusual about it.
 * It only describes the price already on the card; it never changes one.
 */
public record PriceEvidence(Level level, String source, List<String> notes) {
    public enum Level {
        HIGH("High"), MEDIUM("Medium"), LOW("Low"), NONE("No price");
        private final String label;
        Level(String label) { this.label = label; }
        public String label() { return label; }
        Level atMost(Level other) { return ordinal() >= other.ordinal() ? this : other; }
    }

    private static final BigDecimal BULK = new BigDecimal("0.25"), EXPENSIVE = new BigDecimal("100"), THIN_RESERVED = new BigDecimal("20");

    public PriceEvidence { notes = List.copyOf(notes); }

    /** @param finish "" normal, "F" foil, "E" etched or "S" surge foil. {@code manual} is true when a person typed the price. */
    public static PriceEvidence of(Card card, String finish, boolean manual, Instant now) {
        String kind = finish == null ? "" : finish.toUpperCase(java.util.Locale.ROOT);
        BigDecimal price = switch (kind) {
            case "F", "S" -> card.hasFoilPrice() ? card.getFoilPriceAsBigDecimal() : null;
            case "E" -> card.hasEtchedPrice() ? card.getEtchedPriceAsBigDecimal() : null;
            default -> card.hasNormalPrice() ? card.getPriceAsBigDecimal() : null;
        };
        var notes = new ArrayList<String>();
        if (manual) return new PriceEvidence(Level.MEDIUM, "Typed by hand", List.of("Not checked against a price list."));
        if (price == null) return new PriceEvidence(Level.NONE, "None", List.of("This finish has no price."));
        if (SecretLair.needsLookUp(card, kind))
            return new PriceEvidence(Level.LOW, "Scryfall", List.of("Secret Lair foil prices are not kept current. Look it up."));

        Level level = Level.HIGH;
        boolean kingdom = card.isCardKingdomPrice(kind);
        String source = kingdom ? "Card Kingdom retail" : "Scryfall (TCGplayer market)";
        if (kingdom) {
            level = level.atMost(Level.MEDIUM);
            notes.add("Scryfall had no price, so Card Kingdom's near-mint retail price is shown.");
        }
        String needed = switch (kind) { case "F", "S" -> "foil"; case "E" -> "etched"; default -> "nonfoil"; };
        if (!card.getFinishes().isEmpty() && !card.getFinishes().contains(needed)) {
            level = level.atMost(Level.LOW);
            notes.add("This printing is not listed as coming in that finish.");
        }

        Long days = ageDays(card.getPriceObservedAt(), now);
        if (days == null) {
            level = level.atMost(Level.MEDIUM);
            notes.add("The date of this price is unknown.");
        } else if (days > 7) {
            level = level.atMost(Level.LOW);
            notes.add("Price is " + days + " days old. Refresh the catalog.");
        } else if (days > 2) {
            level = level.atMost(Level.MEDIUM);
            notes.add("Price is " + days + " days old.");
        } else notes.add(days == 0 ? "Price is from today." : "Price is " + days + " day" + (days == 1 ? "" : "s") + " old.");

        if (price.compareTo(EXPENSIVE) >= 0) {
            level = level.atMost(Level.MEDIUM);
            notes.add("High value: check a second source before paying.");
        } else if (card.isReserved() && price.compareTo(THIN_RESERVED) >= 0) {
            level = level.atMost(Level.MEDIUM);
            notes.add("Reserved List cards sell rarely, so the market price moves a lot.");
        } else if (price.compareTo(BULK) < 0) notes.add("Bulk-level price; the rarity floor may apply.");
        return new PriceEvidence(level, source, notes);
    }

    public static PriceEvidence of(Card card, String finish, boolean manual) { return of(card, finish, manual, Instant.now()); }

    private static Long ageDays(String observed, Instant now) {
        if (observed == null || observed.isBlank() || "unknown".equals(observed)) return null;
        try {
            Instant at = OffsetDateTime.parse(observed).toInstant();
            return Math.max(0, Duration.between(at, now).toDays());
        } catch (java.time.format.DateTimeParseException failure) { return null; }
    }

    /** Whether the price deserves a warning mark in a table. */
    public boolean warns() { return level == Level.LOW || level == Level.NONE; }

    /** One short line, e.g. "Price confidence: Medium (Card Kingdom retail)". */
    public String summary() { return "Price confidence: " + level.label() + (level == Level.NONE ? "" : " — " + source); }

    /** Summary plus reasons as small HTML, for tooltips and labels. */
    public String html() {
        var text = new StringBuilder("<b>").append(summary()).append("</b>");
        for (String note : notes) text.append("<br>• ").append(note.replace("&", "&amp;").replace("<", "&lt;"));
        return text.toString();
    }
}
