package com.cardpricer.service;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SetPricerFilterTest {
    private static JSONObject card(String number) {
        return new JSONObject().put("name","Card " + number).put("set","war")
                .put("set_name","War of the Spark").put("set_type","expansion")
                .put("collector_number",number).put("games",new JSONArray(List.of("paper","arena")))
                .put("prices",new JSONObject().put("usd","1.00").put("usd_foil","5.00"));
    }

    @Test void filtersActualSetCardsAcrossPagesButKeepsPaperPrintingsAndStarVariants() throws Exception {
        var first = new JSONArray().put(card("13")).put(card("13★").put("lang","ja"))
                .put(card("14").put("oversized",true))
                .put(card("15").put("digital",true))
                .put(card("16").put("games",new JSONArray(List.of("arena","mtgo"))))
                .put(card("17").put("set_name","2029 Heroes of the Realm"))
                .put(card("18").put("set","h17"))
                .put(card("19").put("layout","art_series"));
        var second = new JSONArray().put(card("20"))
                .put(card("21").put("layout","token"))
                .put(card("22").put("set_type","memorabilia"));
        var api = new ScryfallApiService() {
            @Override public JSONObject makeApiCall(String url) {
                boolean more = !url.equals("page2");
                return new JSONObject().put("data",more ? first : second).put("has_more",more).put("next_page","page2");
            }
        };
        var cards = api.fetchCardsFromSet("war");
        assertEquals(List.of("13","13★","20"),cards.stream().map(c -> c.getCollectorNumber()).toList());
        assertEquals(List.of("WAR 13","WAR 13f","WAR 13j","WAR 13jf","WAR 20","WAR 20f"),
                CsvExportService.flattenCards(cards).stream().map(c -> c.getSetCollectorCode()).toList());
        // Exact manual lookups remain available, outside the bulk-pricing filter.
        assertEquals("14",api.parseCardFromJson(card("14").put("oversized",true)).getCollectorNumber());
    }
}
