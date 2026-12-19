package com.cardpricer.util;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class CardCodeParserTest {
    @ParameterizedTest
    @CsvSource({
            "WAR13jf, war, 13★, F",
            "WAR 13j, war, 13★, ''",
            "WAR 13starf, war, 13★, F",
            "WAR 13*f, war, 13★, F",
            "PTHS 180*f, pths, 180★, F",
            "PWAR 220s*f, pwar, 220s★, F",
            "PLST WAR 13jf, plst, WAR-13★, F",
            "40K 129*s, 40k, 129★, S",
            "40k129s, 40k, 129★, S",
            "PEOE 210sf, peoe, 210s, F",
            "PEOE 210pf, peoe, 210p, F",
            "peoe 219pf, peoe, 219p, F",
            "peoe 219sf, peoe, 219s, F",
            "peoe210SF, peoe, 210s, F",
            "PWAR 220s★f, pwar, 220s★, F",
            "PEOE 210s F, peoe, 210s, F",
            "PEOE 210s, peoe, 210s, ''",
            "PWAR 220s, pwar, 220s, ''",
            "PEOE 210 s, peoe, 210, S",
            "PEOE 210ss, peoe, 210s, S",
            "PIP 882s, pip, 882, S",
            "PIP 882 S, pip, 882, S",
            "PIP 882f, pip, 882, F",
            "TST 73★s, tst, 73★, S",
            "TST 73★f, tst, 73★, F",
            "TST 73★ e, tst, 73★, E",
            "TST 73★, tst, 73★, ''",
            "PLST ARB 73★e, plst, ARB-73★, E",
            "PLST ARB-73s, plst, ARB-73, S",
            "CHR143Bf, chr, 143b, F",
            "CHR143B, chr, 143b, ''",
            "TDM 3e, tdm, 3, E",
            "40k 129s, 40k, 129★, S",
            "40K 129 S, 40k, 129★, S",
            "40K 129★s, 40k, 129★, S",
            "40K 129★ F, 40k, 129★, F",
            "40K 129, 40k, 129, ''",
            "C17 149, c17, 149, ''"
    })
    void finishIsSeparateFromExactCollectorNumberAndSurvivesEnterFormatting(
            String input, String set, String number, String finish) {
        var parsed=CardCodeParser.parse(input);
        assertNotNull(parsed,input);
        assertEquals(set,parsed.setCode);
        assertEquals(number,parsed.collectorNumber);
        assertEquals(finish,parsed.finish);
        // Trade entry formats the text on Enter, then parses it again to look up the card.
        String display=CardCodeParser.format(parsed);
        var reparsed=CardCodeParser.parse(display);
        assertNotNull(reparsed,display);
        assertEquals(set,reparsed.setCode,display);
        assertEquals(number,reparsed.collectorNumber,display);
        assertEquals(finish,reparsed.finish,display);
        assertEquals(display,CardCodeParser.format(reparsed));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Black Lotus", "Lightning Bolt", "PEOE", "PEOE nope", "TDM ARB 3", ""})
    void namesAndInvalidCodesAreNotParsed(String input) {
        assertNull(CardCodeParser.parse(input));
    }

    @org.junit.jupiter.api.Test void formatsSpecialCodesWithKeyboardAliases() {
        assertEquals("40K 129s",CardCodeParser.format(CardCodeParser.parse("40K 129★s")));
        assertEquals("WAR 13j f",CardCodeParser.format(CardCodeParser.parse("WAR 13★f")));
        assertEquals("PTHS 180* f",CardCodeParser.format(CardCodeParser.parse("PTHS 180★f")));
    }

    /** Parses with these (set:number) printings in the catalog, then puts the real catalog back. */
    private static void withPrintings(Runnable test,String... printings) {
        var known=java.util.Set.of(printings);
        var previous=CardCodeParser.useCatalog((set,number)->known.contains(set+":"+number.toLowerCase(java.util.Locale.ROOT)));
        try { test.run(); } finally { CardCodeParser.useCatalog(previous); }
    }

    private static void assertParses(String input,String set,String number,String finish) {
        var parsed=CardCodeParser.parse(input);
        assertNotNull(parsed,input);
        assertEquals(set+"|"+number+"|"+finish,parsed.setCode+"|"+parsed.collectorNumber+"|"+parsed.finish,input);
        var again=CardCodeParser.parse(CardCodeParser.format(parsed));
        assertNotNull(again,CardCodeParser.format(parsed));
        assertEquals(set+"|"+number+"|"+finish,again.setCode+"|"+again.collectorNumber+"|"+again.finish,CardCodeParser.format(parsed));
    }

    @ParameterizedTest
    @CsvSource({"TMH3 29, tmh3, 29, ''","MMH2 5f, mmh2, 5, F","AMH3 12, amh3, 12, ''","CMB1 3 e, cmb1, 3, E",
            "PMH3 129s, pmh3, 129s, ''","PMH3 129sf, pmh3, 129s, F","tmh329f, tmh, 329, F","TDM3f, tdm, 3, F"})
    void setCodesContainingDigitsStayWhole(String input,String set,String number,String finish) {
        assertParses(input,set,number,finish);
    }

    @org.junit.jupiter.api.Test void jvcIsTheShopsOriginalDeckAndJvcaReachesTheAnthology() {
        assertParses("JVC 1","dd2","1","");
        assertParses("JVCA 1f","jvc","1","F");
        assertEquals("JVCA 1",CardCodeParser.format(new com.cardpricer.model.ParsedCode("JVC","1","")));
        assertEquals("jvc",CardCodeParser.forLookup("JVC","1","").setCode,"Deck exports carry Scryfall codes");
        assertEquals("chk",CardCodeParser.forLookup("COK","1","").setCode);
    }

    @org.junit.jupiter.api.Test void aRealPrintingWinsOverReadingAFinishOffItsNumber() {
        withPrintings(()->{
            assertParses("UST 165e","ust","165e","");
            assertParses("UST 165ef","ust","165e","F");
            assertParses("unf206f","unf","206f","");
            assertParses("ASTX 18s","astx","18s","");
            assertParses("PF25 1F","pf25","1f","");
            assertParses("PF25 1 f","pf25","1","F");
            assertEquals("PF25 1 f",CardCodeParser.format(new com.cardpricer.model.ParsedCode("pf25","1","F")));
            assertParses("PF25 2f","pf25","2","F");
        },"ust:165e","unf:206f","astx:18s","astx:18","pf25:1","pf25:1f","pf25:2");
        assertParses("40K 129s","40k","129★","S");
        assertParses("WAR 13jf","war","13★","F");
        assertParses("PEOE 219sf","peoe","219s","F");
    }

    @org.junit.jupiter.api.Test void letterLeadingAndDashedNumbersParseWhenTheCatalogHasThem() {
        withPrintings(()->{
            assertParses("WC01 ab319","wc01","ab319","");
            assertParses("wc01 AB319f","wc01","ab319","F");
            assertParses("PMEI 2024-5","pmei","2024-5","");
            assertParses("PMEI 2024-5 f","pmei","2024-5","F");
            assertParses("MED GR4 f","med","gr4","F");
            assertParses("TDD1 T3","tdd1","t3","");
            assertParses("PLST TD0 A80","plst","TD0-a80","");
            assertParses("SLD ifiyw-3","sld","ifiyw-3","");
            assertParses("SLD 681Φ","sld","681φ","");
            assertParses("WC00 00","wc00","00","");
            assertParses("WC00 0","wc00","0","");
            assertNull(CardCodeParser.parse("Sol Ring"));
            assertNull(CardCodeParser.parse("PMEI 2024-6"));
        },"wc01:ab319","pmei:2024-5","med:gr4","tdd1:t3","plst:td0-a80","sld:ifiyw-3","sld:681φ","wc00:0","wc00:00");
        assertNull(CardCodeParser.parse("WC01 ab319"),"Unknown without a catalog");
    }

    @org.junit.jupiter.api.Test @org.junit.jupiter.api.Timeout(2)
    void veryLongInputIsRejectedQuickly() {
        String digits="1".repeat(200_000);
        assertNull(CardCodeParser.parse("tdm "+digits+"!"));
        assertNull(CardCodeParser.parse("tdm 1"+"*".repeat(200_000)+"!"));
    }
}
