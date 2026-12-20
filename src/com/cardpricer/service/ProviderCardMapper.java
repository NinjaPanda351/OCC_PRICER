package com.cardpricer.service;

import com.cardpricer.model.Card;
import org.json.JSONArray;
import org.json.JSONObject;

/** One lossless mapper for provider responses, catalog snapshots and trade recovery. */
public final class ProviderCardMapper {
    private ProviderCardMapper() {}
    public static Card fromJson(JSONObject json) {
        Card card = new Card(json.getString("name"), shared(json.getString("set").toUpperCase(java.util.Locale.ROOT)),
                json.getString("collector_number"));
        card.setProviderId(json.optString("id", ""));
        card.setPriceObservedAt(shared(json.optString("price_observed_at","unknown")));
        card.setLanguage(shared(json.optString("lang", "en")));
        card.setRarity(shared(json.optString("rarity", "unknown")));
        card.setArtist(shared(json.optString("artist", "")));
        JSONObject prices = json.optJSONObject("prices");
        if (prices != null) {
            card.setPrice(prices.optString("usd", null));
            card.setFoilPrice(prices.optString("usd_foil", null));
            card.setEtchedPrice(prices.optString("usd_etched", null));
        }
        card.setReserved(json.optBoolean("reserved", false));
        JSONArray effects = json.optJSONArray("frame_effects");
        if (effects != null) card.setFrameEffects(strings(effects));
        JSONArray finishes = json.optJSONArray("finishes");
        if (finishes != null) card.setFinishes(strings(finishes));
        JSONArray promoTypes = json.optJSONArray("promo_types");
        if (promoTypes != null) card.setPromoTypes(strings(promoTypes));
        JSONObject images = json.optJSONObject("image_uris");
        JSONArray faces = json.optJSONArray("card_faces");
        if (faces != null && !faces.isEmpty()) {
            card.setFacesJson(faces.toString());
            JSONObject face = faces.getJSONObject(0);
            if (images == null) images = face.optJSONObject("image_uris");
            if (card.getArtist().isBlank()) card.setArtist(face.optString("artist", ""));
        }
        if (images != null) card.setImageUrl(images.optString("normal", null));
        card.setSearchText(searchText(json));
        // isNull covers both a missing key and an explicit JSON null.
        card.setTcgplayerIds(json.isNull("tcgplayer_id") ? "" : json.get("tcgplayer_id").toString(),
                json.isNull("tcgplayer_etched_id") ? "" : json.get("tcgplayer_etched_id").toString());
        return card;
    }
    /** Printings repeat the same text, artist, set and finishes, so the catalog keeps one copy of each. */
    private static final java.util.Map<Object,Object> SHARED = new java.util.concurrent.ConcurrentHashMap<>();
    @SuppressWarnings("unchecked")
    private static <T> T shared(T value) {
        if (SHARED.size() > 200_000) return value;
        Object first = SHARED.putIfAbsent(value, value);
        return first == null ? value : (T) first;
    }
    private static java.util.List<String> strings(JSONArray array) {
        var values = new String[array.length()];
        for (int i = 0; i < values.length; i++) values[i] = array.get(i).toString();
        return shared(java.util.List.of(values));
    }
    private static String searchText(JSONObject json) {
        String text = json.optString("search_text", null);
        if (text == null) {
            var parts = new StringBuilder();
            JSONArray faces = json.optJSONArray("card_faces");
            if (faces != null && !faces.isEmpty()) {
                for (int i = 0; i < faces.length(); i++) {
                    JSONObject face = faces.getJSONObject(i);
                    parts.append(face.optString("oracle_text", "")).append(' ');
                }
            }
            if (parts.isEmpty() || json.has("oracle_text")) {
                parts.append(json.optString("oracle_text", ""));
            }
            text = parts.toString().replaceAll("\\s+", " ").trim();
        }
        return shared(text);
    }
    public static JSONObject toJson(Card card) { return toJson(card, false); }
    /** The catalog cache also keeps the searchable rules text; trade files and drafts do not. */
    public static JSONObject toJson(Card card, boolean withSearchText) {
        JSONObject json = new JSONObject().put("name", card.getName()).put("set", card.getSetCode())
                .put("collector_number", card.getCollectorNumber()).put("id", card.getProviderId())
                .put("lang", card.getLanguage()).put("rarity", card.getRarity()).put("artist", card.getArtist())
                .put("reserved", card.isReserved()).put("frame_effects", card.getFrameEffects())
                .put("finishes", card.getFinishes());
        if (!card.getPromoTypes().isEmpty()) json.put("promo_types", card.getPromoTypes());
        json.put("price_observed_at",card.getPriceObservedAt());
        if (!card.getTcgplayerId().isEmpty()) json.put("tcgplayer_id", card.getTcgplayerId());
        if (!card.getTcgplayerEtchedId().isEmpty()) json.put("tcgplayer_etched_id", card.getTcgplayerEtchedId());
        if (withSearchText && !card.getSearchText().isEmpty()) json.put("search_text", card.getSearchText());
        JSONObject prices = new JSONObject();
        if (card.hasNormalPrice()) prices.put("usd", card.getPrice());
        if (card.hasFoilPrice()) prices.put("usd_foil", card.getFoilPrice());
        if (card.hasEtchedPrice()) prices.put("usd_etched", card.getEtchedPrice());
        json.put("prices", prices);
        if (card.getImageUrl() != null) json.put("image_uris", new JSONObject().put("normal", card.getImageUrl()));
        if (card.getFacesJson() != null) json.put("card_faces", new JSONArray(card.getFacesJson()));
        return json;
    }
}
