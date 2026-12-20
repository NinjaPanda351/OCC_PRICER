package com.cardpricer.pricing;

import com.cardpricer.model.Card;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.prefs.Preferences;

/**
 * The price of a card in a given condition. Near mint is the card's market price. A worn condition uses TCGplayer's own
 * price for that condition when there are enough listings to trust it, never above near mint or a better condition's
 * real price (an estimate does not cap it); otherwise it
 * falls back to the condition percentages and says so, so the line can be checked.
 */
public final class ConditionPricing {
    public enum Basis {
        /** Near mint: the card's market price. */ NEAR_MINT,
        /** TCGplayer's price for this condition. */ TCGPLAYER,
        /** Percentages by choice (the setting is off). */ PERCENTAGE,
        /** Percentages because there was no usable TCGplayer price; deserves a look. */ FALLBACK
    }
    public record Quote(BigDecimal value, Basis basis, String note) {
        public boolean flagged() { return basis == Basis.FALLBACK; }
    }

    /** Fewer active listings than this and a condition's "market" price is too thin to trust. */
    public static final int MIN_LISTINGS = 3;
    public static final String PREFERENCE = "conditionPrices.tcgplayer";
    private static final String[] ORDER = {"NM", "LP", "MP", "HP", "DMG"};

    /** Where installations already store the setting: the node of this class's original package. */
    private static final String NODE = "/com/cardpricer/service";
    private static Preferences preferences() { return Preferences.userRoot().node(NODE); }

    private final PricingService pricing;
    private final TcgConditionPrices tcg;
    private final java.util.function.BooleanSupplier enabled;

    public ConditionPricing(PricingService pricing, TcgConditionPrices tcg, java.util.function.BooleanSupplier enabled) {
        this.pricing = pricing; this.tcg = tcg; this.enabled = enabled;
    }

    /** The app's setting and the shared TCGplayer data. */
    public static ConditionPricing standard(PricingService pricing) {
        return new ConditionPricing(pricing, TcgConditionPrices.shared(), ConditionPricing::enabledInSettings);
    }
    public static boolean enabledInSettings() { return preferences().getBoolean(PREFERENCE, true); }
    public static void setEnabledInSettings(boolean on) { preferences().putBoolean(PREFERENCE, on); }

    /** @param unitPrice the near-mint market price of the card's finish, before rarity floors and rounding */
    public Quote quote(Card card, String finish, String condition, BigDecimal unitPrice) {
        BigDecimal base = pricing.applyPricingRules(unitPrice, card.getRarity());
        int index = indexOf(condition);
        if (index == 0) return new Quote(base, Basis.NEAR_MINT, "");
        if (!enabled.getAsBoolean()) return new Quote(pricing.applyConditionMultiplier(base, ORDER[index]), Basis.PERCENTAGE, "Condition percentages");
        BigDecimal ceiling = base;
        Quote quote = null;
        for (int i = 1; i <= index; i++) {   // a worse condition never prices above a better one with a real price
            quote = single(card, finish, ORDER[i], base, ceiling);
            if (quote.basis() == Basis.TCGPLAYER) ceiling = quote.value(); // an estimate must not drag a real price down
        }
        return quote;
    }

    private Quote single(Card card, String finish, String condition, BigDecimal base, BigDecimal ceiling) {
        var found = tcg.find(card, finish, condition);
        String problem = found.problem();
        int listings = found.found() ? found.sku().listings() : 0;
        if (found.found() && (listings == TcgConditionPrices.UNKNOWN || listings >= MIN_LISTINGS)) {
            // Rarity minimums are for near mint only; "common" rounds the same way and keeps just the 10c floor.
            BigDecimal real = pricing.applyPricingRules(found.sku().market(), "common");
            boolean held = real.compareTo(ceiling) > 0;
            return new Quote(real.min(ceiling), Basis.TCGPLAYER, "TCGplayer " + condition + " market $" + found.sku().market().toPlainString()
                    + (listings == TcgConditionPrices.UNKNOWN ? " (listing count not reported)" : " (" + listings + " listings)") + (held ? ", held to the better condition's price" : ""));
        }
        if (found.found()) problem = "TCGplayer " + condition + " has only " + found.sku().listings() + " listing" + (found.sku().listings() == 1 ? "" : "s");
        BigDecimal percentage = pricing.applyConditionMultiplier(base, condition).min(ceiling);
        return new Quote(percentage, Basis.FALLBACK, "Used the condition percentage: " + problem + ".");
    }

    private static int indexOf(String condition) {
        String wanted = condition == null ? "NM" : condition.toUpperCase(Locale.ROOT);
        for (int i = 0; i < ORDER.length; i++) if (ORDER[i].equals(wanted)) return i;
        return 0;
    }
}
