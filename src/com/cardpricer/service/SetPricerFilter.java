package com.cardpricer.service;

import org.json.JSONObject;
import java.util.Locale;
import java.util.Set;

/** Only physical, ordinary-sized card products belong in bulk price uploads. */
final class SetPricerFilter {
    private static final Set<String> EXCLUDED_TYPES = Set.of(
            "promo", "token", "memorabilia", "minigame", "alchemy", "vanguard");
    private static final Set<String> EXCLUDED_LAYOUTS = Set.of(
            "token", "double_faced_token", "emblem", "art_series", "vanguard", "planar", "scheme");

    private SetPricerFilter() {}

    private static boolean excludedProduct(String code, String name, String type) {
        String normalized = name.toLowerCase(Locale.ROOT);
        return EXCLUDED_TYPES.contains(type.toLowerCase(Locale.ROOT))
                || code.equalsIgnoreCase("h17") || code.equalsIgnoreCase("phtr")
                || code.toLowerCase(Locale.ROOT).matches("ph\\d{2}")
                || normalized.contains("heroes of the realm") || normalized.contains("hascon")
                || normalized.contains("oversized") || normalized.contains("alchemy")
                || normalized.contains("arena") || normalized.endsWith("art series")
                || normalized.endsWith("front cards");
    }

    static boolean includeSet(JSONObject set) {
        return !set.optBoolean("digital") && !set.optBoolean("oversized")
                && !excludedProduct(set.getString("code"), set.getString("name"), set.getString("set_type"));
    }

    static boolean includeCard(JSONObject card) {
        if (card.optBoolean("digital") || card.optBoolean("oversized")) return false;
        var games = card.optJSONArray("games");
        if (games != null && !games.toList().contains("paper")) return false;
        return !EXCLUDED_LAYOUTS.contains(card.optString("layout"))
                && !excludedProduct(card.optString("set"), card.optString("set_name"), card.optString("set_type"));
    }
}
