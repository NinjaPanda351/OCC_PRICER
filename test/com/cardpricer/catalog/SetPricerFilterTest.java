package com.cardpricer.catalog;

import com.cardpricer.pos.CsvExportService;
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
        assertEquals(List.of("WAR 13","WAR 13F","WAR 13j","WAR 13jF","WAR 20","WAR 20F"),
                CsvExportService.flattenCards(cards).stream().map(c -> c.getSetCollectorCode()).toList());
        // Exact manual lookups remain available, outside the bulk-pricing filter.
        assertEquals("14",api.parseCardFromJson(card("14").put("oversized",true)).getCollectorNumber());
    }

    private static JSONObject set(String code,String name,String type) {
        return new JSONObject().put("code",code).put("name",name).put("set_type",type);
    }

    @Test void leavesOutTheSetsTheShopDoesNotPrice() {
        var codes = List.of("fbb","4bb","sum","bchr","ren","rin","dkm","cp1","cp2","cp3","w16","w17","q06","q07","itp");
        for (String code : codes) {
            assertFalse(SetPricerFilter.includeSet(set(code,"Any "+code,"core")),code);
            assertFalse(SetPricerFilter.includeSet(set(code.toUpperCase(),"Any "+code,"expansion")),code);
            assertTrue(SetCatalogService.bundled().sets().stream()
                    .noneMatch(entry -> entry.code().equalsIgnoreCase(code) || entry.apiCode().equalsIgnoreCase(code)), code);
        }
        assertTrue(SetPricerFilter.includeSet(set("3ed","Revised Edition","core")));
    }

    @Test void dropsPlanechaseOldUnplayableAndTokenSets() {
        for (String code : List.of("lea","leb","2ed","arn","atq","leg","drk"))
            assertFalse(SetPricerFilter.includeSet(set(code,"Old "+code,"core")),code);
        assertTrue(SetPricerFilter.includeSet(set("hop","Planechase","planechase")));
        assertTrue(SetPricerFilter.includeSet(set("pc2","Planechase 2012","planechase")));
        assertTrue(SetPricerFilter.includeSet(set("e01","Archenemy","archenemy")));
        assertFalse(SetPricerFilter.includeSet(set("twar","War Tokens","token")));
        assertFalse(SetPricerFilter.includeSet(set("wc97","World Championship Decks 1997","memorabilia")));
        assertFalse(SetPricerFilter.includeSet(set("cei","Intl. Collectors\u2019 Edition","core")));
        assertFalse(SetPricerFilter.includeSet(set("pcel","Celebration Cards","funny")));
        for (String name : List.of("The List","Unfinity Sticker Sheets","Planechase Planes","Archenemy Schemes","Mystery Booster Playtest Cards"))
            assertFalse(SetPricerFilter.includeSet(set("xyz",name,"funny")),name);
        for (String code : List.of("ugl","unh","ust","und","ounk","unk","ulst","punk","ptg","hho","cmb1","cmb2"))
            assertFalse(SetPricerFilter.includeSet(set(code,"Weird "+code,"funny")),code);
        assertFalse(SetPricerFilter.includeSet(set("ps11","Salvat 2011","box")));
        for (String code : List.of("slz","slc","slu","g18"))
            assertTrue(SetPricerFilter.includeSet(set(code,"Box "+code,"box")),code);
        assertTrue(SetPricerFilter.includeSet(set("sld","Secret Lair Drop","box")));
        assertTrue(SetPricerFilter.includeSet(set("unf","Unfinity","funny")));
        assertTrue(SetPricerFilter.includeSet(set("3ed","Revised Edition","core")));
        assertTrue(SetPricerFilter.includeSet(set("3ed","Revised Edition","core")));
    }
}
