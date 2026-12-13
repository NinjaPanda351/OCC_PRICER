package com.cardpricer.util;

import com.cardpricer.model.Card;

/** Scryfall does not keep Secret Lair foil prices current, so they are zeroed and looked up by hand. */
public final class SecretLair {
    public static final String LOOK_UP = "Secret Lair foil prices are not reliable. Look up the current price.";

    private SecretLair() {}

    /** Call on freshly loaded provider data only, never on a price a person entered. */
    public static Card zeroFoilPrices(Card card) {
        if (!"SLD".equalsIgnoreCase(card.getSetCode())) return card;
        if (card.hasFoilPrice() || card.getFinishes().contains("foil")) card.setFoilPrice("0.00");
        if (card.hasEtchedPrice() || card.getFinishes().contains("etched")) card.setEtchedPrice("0.00");
        return card;
    }

    /** True while a Secret Lair foil, etched or surge price is still unset. */
    public static boolean needsLookUp(Card card, String finish) {
        if (card == null || finish == null || !"SLD".equalsIgnoreCase(card.getSetCode())) return false;
        return switch (finish.toUpperCase(java.util.Locale.ROOT)) {
            case "F", "S" -> card.hasFoilPrice() && card.getFoilPriceAsBigDecimal().signum() == 0;
            case "E" -> card.hasEtchedPrice() && card.getEtchedPriceAsBigDecimal().signum() == 0;
            default -> false;
        };
    }
}
