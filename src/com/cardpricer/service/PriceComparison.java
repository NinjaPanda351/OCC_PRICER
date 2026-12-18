package com.cardpricer.service;

import com.cardpricer.model.Card;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BiFunction;

/** Side-by-side prices for one card from the different sources, assembled without touching the network. */
public final class PriceComparison {
    /** One figure to show: {@code text} is "—" when there is none, and {@code tooltip} says why (or null). */
    public record Entry(String label, String text, String tooltip) {}

    private PriceComparison() {}

    public static java.util.List<Entry> build(Card card, String finish, String condition, BigDecimal scryfallMarket,
                                              TcgConditionPrices tcg, CardKingdomPrices kingdom) {
        return build(card, finish, condition, scryfallMarket,
                (c, f) -> tcg.find(c, f, condition), (c, f) -> kingdom.retail(c, f));
    }

    public static java.util.List<Entry> build(Card card, String finish, String condition, BigDecimal scryfallMarket,
                                              BiFunction<Card, String, TcgConditionPrices.Lookup> tcg,
                                              BiFunction<Card, String, Optional<BigDecimal>> kingdom) {
        String cond = condition == null || condition.isBlank() ? "NM" : condition.toUpperCase(Locale.ROOT);
        var tcgLookup = tcg.apply(card, finish);
        var sku = tcgLookup == null ? null : tcgLookup.sku();
        String problem = tcgLookup == null ? "TCGplayer prices are unavailable" : tcgLookup.problem();
        var ck = kingdom.apply(card, finish);
        return java.util.List.of(
                new Entry("Scryfall/TCGplayer market (NM)", money(scryfallMarket), scryfallMarket == null || scryfallMarket.signum() <= 0 ? "No market price for this finish" : null),
                new Entry("TCGplayer " + cond + " market", sku == null ? "—" : money(sku.market()), sku == null ? problem : null),
                new Entry("TCGplayer " + cond + " low", sku == null ? "—" : money(sku.low()), sku == null ? problem : null),
                new Entry("Card Kingdom retail (NM)", ck.map(PriceComparison::money).orElse("—"),
                        ck.isPresent() ? null : "Card Kingdom prices are not loaded, or have no price for this printing"));
    }

    private static String money(BigDecimal value) {
        return value == null || value.signum() <= 0 ? "—" : String.format(Locale.ROOT, "$%.2f", value);
    }
}
