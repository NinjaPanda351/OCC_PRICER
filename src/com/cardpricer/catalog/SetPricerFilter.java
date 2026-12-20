package com.cardpricer.catalog;

import org.json.JSONObject;
import java.util.Locale;
import java.util.Set;

/** Only physical, ordinary-sized card products belong in bulk price uploads. */
final class SetPricerFilter {
    private static final Set<String> EXCLUDED_TYPES = Set.of(
            "promo", "token", "memorabilia", "minigame", "alchemy", "vanguard");
    /** Hidden from the set list only; their cards can still be priced. */
    private static final Set<String> LIST_HIDDEN_TYPES = Set.of("treasure_chest", "funny", "box");
    /** Alpha-era and other sets hidden from the set list. */
    private static final Set<String> LIST_HIDDEN_CODES = Set.of(
            "lea", "leb", "2ed", "arn", "atq", "leg", "drk", "30a", "ptc",
            "ounk", "unk", "ulst", "punk", "ptg", "hho", "cmb1", "cmb2");
    /** Never offered in the set pricer, even when the POS knows the code. Their cards can still be looked up by code. */
    private static final Set<String> NOT_PRICED_CODES = Set.of(
            "fbb", "4bb", "sum", "bchr", "ren", "rin", "dkm", "cp1", "cp2", "cp3",
            "w16", "w17", "q06", "q07", "itp");
    private static final Set<String> EXCLUDED_LAYOUTS = Set.of(
            "token", "double_faced_token", "emblem", "art_series", "vanguard", "planar", "scheme");

    private SetPricerFilter() {}

    /** @return {@code true} for a set the set pricer never lists; takes a POS or Scryfall code in any case */
    static boolean notPriced(String code) {
        return NOT_PRICED_CODES.contains(code.toLowerCase(Locale.ROOT));
    }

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

    private static final java.util.List<String> EVENT_WORDS = java.util.List.of(
            "world championship", "collectors' edition", "collectors\u2019 edition", "pro tour", "gold-bordered",
            "celebration", "prerelease", "launch party", "game day", "magic online", "friday night",
            "grand prix", "judge gift", "player rewards", "duels of the planeswalkers", "championship",
            "league", "release event", "store championship", "rptq", "magic player");

    private static boolean eventSet(String name) {
        return name.startsWith("the list") || name.endsWith(" planes") || name.endsWith(" schemes")
                || name.contains("sticker") || name.contains("playtest") || name.contains("unknown event")
                || EVENT_WORDS.stream().anyMatch(name::contains);
    }

    static boolean includeSet(JSONObject set) {
        String code = set.getString("code").toLowerCase(Locale.ROOT);
        String name = set.getString("name").toLowerCase(Locale.ROOT);
        if (notPriced(code)) return false;
        boolean hidden = !com.cardpricer.util.SetList.hasCustomCode(code) && !code.equals("unf")
                && !com.cardpricer.util.SetList.isValidSetCode(com.cardpricer.util.SetList.fromScryfallCode(code))
                && (LIST_HIDDEN_CODES.contains(code) || LIST_HIDDEN_TYPES.contains(set.optString("set_type").toLowerCase(Locale.ROOT))
                || eventSet(name));
        return !hidden && !set.optBoolean("digital") && !set.optBoolean("oversized")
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
