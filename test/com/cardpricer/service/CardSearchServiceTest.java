package com.cardpricer.service;

import com.cardpricer.exception.ScryfallApiException;
import com.cardpricer.gui.dialog.CardSearchPresenter;
import com.cardpricer.model.*;
import com.cardpricer.util.CardCodeParser;
import org.json.*;
import org.junit.jupiter.api.Test;
import javax.swing.SwingUtilities;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class CardSearchServiceTest {
    static Card card(String name,String set,String number) {
        var card=new Card(name,set,number);card.setProviderId(set+"-"+number);card.setPrice("10.00");card.setFoilPrice("20.00");card.setRarity("rare");return card;
    }
    static class Catalog implements SearchableCardRepository {
        volatile long version=1;
        private volatile List<Card> cards;
        private volatile CardNameIndex index;
        Catalog(Card... cards) { replace(cards); }
        void replace(Card... cards) { this.cards=Arrays.stream(cards).map(Card::copy).toList();index=new CardNameIndex(this.cards.stream().map(ProviderPrinting::from).toList());version++; }
        public long generation() { return version; }
        public boolean isLoaded() { return true; }
        public Optional<Card> lookup(String set,String number) { return cards.stream().filter(c->set.equalsIgnoreCase(c.getSetCode()) && number.equalsIgnoreCase(c.getCollectorNumber())).findFirst().map(Card::copy); }
        public CardNameIndex.Matches searchNames(String query,String set,int limit) { return index.search(query,set,limit); }
        @Override public CardNameIndex.Matches searchNumber(String number,String set,String rarity,int limit,int offset) { return index.searchNumber(number,set,rarity,limit,offset); }
        @Override public CardNameIndex.Matches searchText(String text,String set,int limit,int offset) { return index.searchText(text,set,limit,offset); }
        @Override public CardNameIndex.Matches searchSimilar(String text,String set,int limit,int offset) { return index.searchSimilar(text,set,limit,offset); }
    }
    private static JSONObject result(Card... cards) { return new JSONObject().put("data",new JSONArray(Arrays.stream(cards).map(ProviderCardMapper::toJson).toList())).put("total_cards",cards.length); }
    private static ScryfallApiService offline() { return new ScryfallApiService() {
        @Override public JSONObject makeApiCall(String url) { throw new AssertionError("Unexpected network lookup: "+url); }
    }; }

    @Test void localNamesRankExactMatchesHandlePunctuationAndPreserveEveryPrinting() throws Exception {
        var cards=new ArrayList<Card>();for(int i=0;i<70;i++) cards.add(card("Sol Ring","TST",Integer.toString(i)));
        cards.add(card("Sol Ring","LEA","123"));cards.add(card("Sol Ring Replica","ZZZ","1"));
        cards.add(card("Urza’s Saga","MH2","259"));cards.add(card("Éowyn, Shieldmaiden","LTC","1"));
        cards.add(card("Fire // Ice","MH2","290"));cards.add(card("B.F.M. (Big Furry Monster)","UGL","28"));
        var search=new CardSearchService(new Catalog(cards.toArray(Card[]::new)),offline());
        var found=search.search("Sol Ring","",false).get(2,TimeUnit.SECONDS);
        assertFalse(found.online());assertEquals(72,found.total());assertEquals(50,found.cards().size());
        assertTrue(found.cards().stream().allMatch(c->c.name().equals("Sol Ring")));
        assertEquals(50,found.cards().stream().map(ProviderPrinting::identity).distinct().count());
        assertEquals("LEA",search.search("sol ring","alpha",false).get().cards().getFirst().identity().set());
        for(String query:List.of("urzas","eowyn","ice fire","B.F.M. (Big Furry Monster)"))
            assertEquals(1,search.search(query,"",false).get().total(),query);
        var changed=card("Sol Ring","LEA","123");changed.setPrice("99.00");
        var catalog=new Catalog(changed);var service=new CardSearchService(catalog,offline());
        assertEquals("99.00",service.search("sol ring","",false).get().cards().getFirst().normalPrice());
        changed.setPrice("1.00");catalog.replace(changed);
        assertEquals("1.00",service.search("sol ring","",false).get().cards().getFirst().normalPrice(),"Refresh invalidates cached results");
    }

    @Test void aSetBeforeOrAfterAPartialNameFiltersToThatSet() throws Exception {
        var search=new CardSearchService(new Catalog(card("Lightning Bolt","3ED","161"),card("Lightning Bolt","LEA","161"),card("Lightning Helix","3ED","1"),
                card("Lightning Bolt","M10","146")),offline());
        var revised=search.search("3ed light bo","",false).get();
        assertEquals(1,revised.total());assertEquals("3ED",revised.cards().getFirst().identity().set());
        assertEquals("LEA",search.search("alpha lightning bolt","",false).get().cards().getFirst().identity().set());
        assertEquals("LEA",search.search("lightning bolt lea","",false).get().cards().getFirst().identity().set());
        assertEquals(3,search.search("lightning bolt","",false).get().total(),"A name that matches on its own is never reinterpreted");
    }

    private static Card withText(Card card,String text,String rarity) { card.setSearchText(text);card.setRarity(rarity);return card; }

    @Test void collectorNumbersMatchWithOrWithoutLeadingZerosAndThePrintedLine() throws Exception {
        var search=new CardSearchService(new Catalog(withText(card("Llanowar Elves","DOM","116"),"","common"),withText(card("Other Rare","ONE","116"),"","rare"),
                withText(card("Star","ONE","116★"),"","rare"),withText(card("Else","ONE","117"),"","rare")),offline());
        assertEquals("DOM",search.search("dom 0116","",false).get().cards().getFirst().identity().set(),"Exact code ignores leading zeros");
        assertEquals(3,search.search("0116","",false).get().total(),"Every printing numbered 116, with or without a star");
        assertEquals(3,search.search("o116","",false).get().total(),"A letter O stands for zero");
        var common=search.search("C 0116","",false).get();
        assertEquals(1,common.total());assertEquals("Llanowar Elves",common.cards().getFirst().name());
        assertEquals(2,search.search("r 116 en","",false).get().total(),"The rarity letter and language narrow the line");
        assertEquals(1,search.search("ONE 116 / 271 R","one",false).get().cards().stream().filter(c->c.identity().collectorNumber().equals("116")).count());
        assertNull(CardSearchService.printedLine("lightning bolt"));
        assertNull(CardSearchService.printedLine("3ed light bo"));
    }

    @Test void rulesTextAndTyposFindCardsWhenTheNameDoesNot() throws Exception {
        var search=new CardSearchService(new Catalog(withText(card("Lightning Bolt","LEA","161"),"Lightning Bolt deals 3 damage to any target.","common"),
                withText(card("Serra Angel","LEA","42"),"Flying, vigilance","uncommon"),withText(card("Giant Growth","LEA","99"),"Target creature gets +3/+3 until end of turn.","common"),
                card("Counterspell","LEA","55")),offline());
        var flying=search.search("flying vigilance","",false).get();
        assertEquals(1,flying.total());assertEquals("Serra Angel",flying.cards().getFirst().name());
        assertEquals(2,search.search("target","",false).get().total());
        assertEquals("Giant Growth",search.search("creature until end","",false).get().cards().getFirst().name());
        assertEquals("Lightning Bolt",search.search("lightnig bolt","",false).get().cards().getFirst().name(),"One missing letter still finds it");
        assertEquals("Counterspell",search.search("countrspell","",false).get().cards().getFirst().name());
    }

    @Test void resultsPageWithoutRepeatingPrintings() throws Exception {
        var cards=new ArrayList<Card>();for(int i=0;i<130;i++) cards.add(card("Sol Ring","S"+String.format("%03d",i),Integer.toString(i)));
        var search=new CardSearchService(new Catalog(cards.toArray(Card[]::new)),offline());
        var seen=new HashSet<ProviderPrinting>();int offset=0;
        while(true) {
            var page=search.search("sol ring","",false,offset,60).get();
            assertEquals(130,page.total());
            if(page.cards().isEmpty()) break;
            for(var card:page.cards()) assertTrue(seen.add(card),"Repeated printing at offset "+offset);
            offset+=page.cards().size();
        }
        assertEquals(130,seen.size());
    }

    @Test void codeSearchRetainsSurgeAndPromoCollectorsAndSelectedFinish() throws Exception {
        var search=new CardSearchService(new Catalog(card("Japanese art","WAR","13★"),card("Old promo","PTHS","180★"),card("Surge","40K","129★"),card("Normal","40K","129"),
                card("Promo","PEOE","219p"),card("Prerelease","PEOE","219s")),offline());
        for(var pair:List.of(new String[]{"40k 129s","129★","S"},new String[]{"peoe 219pf","219p","F"},new String[]{"peoe 219sf","219s","F"})) {
            var found=search.search(pair[0],"",false).get();
            assertEquals(pair[1],found.cards().getFirst().identity().collectorNumber());assertEquals(pair[2],found.suggestedFinish());
        }
        assertEquals("219s",search.search("219sf","peoe",false).get().cards().getFirst().identity().collectorNumber());
        assertEquals("13★",search.search("WAR13jf","",false).get().cards().getFirst().identity().collectorNumber());
        assertEquals("13★",search.search("13jf","war",false).get().cards().getFirst().identity().collectorNumber());
        assertEquals("180★",search.search("180*f","pths",false).get().cards().getFirst().identity().collectorNumber());
    }

    @Test void identicalOnlineRequestsAreSharedAndCachedWithoutSharingMutableCards() throws Exception {
        var started=new CountDownLatch(1);var release=new CountDownLatch(1);var calls=new AtomicInteger();
        var api=new ScryfallApiService() {
            @Override public JSONObject makeApiCall(String url) {
                calls.incrementAndGet();started.countDown();await(release);
                var card=card("Missing card","TST","1");
                return url.contains("/cards/tst/1") ? ProviderCardMapper.toJson(card) : result(card);
            }
        };
        var catalog=new Catalog();var search=new CardSearchService(catalog,api);
        var first=search.search("Missing card","",false);
        try {
            assertTrue(started.await(2,TimeUnit.SECONDS));
            var second=search.search("Missing card","",false);first.cancel(false);release.countDown();
            assertEquals(1,second.get(2,TimeUnit.SECONDS).total());
            assertEquals(1,search.search("Missing card","",false).get().total());assertEquals(1,calls.get());
        } finally { release.countDown(); }
        var one=search.lookup(CardCodeParser.parse("TST 1")).get();one.setPrice("99");
        var two=search.lookup(CardCodeParser.parse("TST 1")).get();assertEquals("10.00",two.getPrice());
    }

    @Test void onlineOperatorsAndSetFiltersRemainOnlineAndFailuresDoNotTriggerFuzzySearch() throws Exception {
        var urls=new ArrayList<String>();
        var api=new ScryfallApiService() {
            @Override public JSONObject makeApiCall(String url) throws ScryfallApiException {
                synchronized(urls) { urls.add(URLDecoder.decode(url,StandardCharsets.UTF_8)); }
                throw new ScryfallApiException(503,"Provider unavailable");
            }
        };
        var search=new CardSearchService(new Catalog(card("Local card","LEA","1")),api);
        assertThrows(ExecutionException.class,()->search.search("t:creature OR t:artifact","alpha",false).get());
        assertEquals(1,urls.size());assertTrue(urls.getFirst().contains("(t:creature OR t:artifact) set:lea"));
        assertThrows(ExecutionException.class,()->search.search("t:creature OR t:artifact","alpha",false).get());
        assertEquals(2,urls.size(),"Failures are retried, never cached or masked as empty results");
        assertThrows(ExecutionException.class,()->search.search("Local card","",true).get(),"Explicit online search bypasses local matches");
        assertEquals(3,urls.size());
    }

    @Test void fuzzyFallbackResolvesTheRequestedSetAndOnlyRunsForNotFound() throws Exception {
        var calls=new AtomicInteger();
        var api=new ScryfallApiService() {
            @Override public JSONObject makeApiCall(String url) throws ScryfallApiException {
                int call=calls.incrementAndGet();
                if(call==1) throw new ScryfallApiException(404,"Not found");
                if(call==2) { assertTrue(url.contains("named?fuzzy="));return ProviderCardMapper.toJson(card("Sol Ring","LTC","1")); }
                assertTrue(URLDecoder.decode(url,StandardCharsets.UTF_8).contains("(!\"Sol Ring\") set:lea"));
                return result(card("Sol Ring","LEA","274"));
            }
        };
        var found=new CardSearchService(new Catalog(),api).search("sl rign","alpha",false).get(2,TimeUnit.SECONDS);
        assertEquals("LEA",found.cards().getFirst().identity().set());assertEquals(3,calls.get());
    }

    @Test void blockedOnlineRequestsCannotDelayLocalResultsOrDeliverStaleViews() throws Exception {
        var started=new CountDownLatch(2);var release=new CountDownLatch(1);
        var api=new ScryfallApiService() {
            @Override public JSONObject makeApiCall(String url) { started.countDown();await(release);return result(card("Late result","TST","1")); }
        };
        var service=new CardSearchService(new Catalog(card("Sol Ring","LEA","274")),api);
        var first=service.search("Missing one","",true);var second=service.search("Missing two","",true);
        var shown=new AtomicReference<String>();var displayed=new CountDownLatch(1);var presenter=new CardSearchPresenter(service);
        try {
            assertTrue(started.await(2,TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(()-> {
                presenter.search("Missing one","",true,r->shown.set("stale"),e->shown.set("error"));
                presenter.cancel(); // Typing invalidates the view before the debounce fires.
                presenter.search("sol ring","",false,r->{shown.set(r.cards().getFirst().name());displayed.countDown();},e->displayed.countDown());
            });
            assertTrue(displayed.await(2,TimeUnit.SECONDS));assertEquals("Sol Ring",shown.get());
            release.countDown();first.get(2,TimeUnit.SECONDS);second.get(2,TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(presenter::close);SwingUtilities.invokeAndWait(()->{});
            assertEquals("Sol Ring",shown.get());
        } finally { release.countDown();SwingUtilities.invokeAndWait(presenter::close); }
    }
    @Test void recentRequestStorageBoundsPendingWorkEvictsOldResultsAndRetriesFailures() throws Exception {
        var requests=new RecentSearches<String,String>(2,java.time.Duration.ofMinutes(1));
        var one=new CompletableFuture<String>();var two=new CompletableFuture<String>();
        var first=requests.get("one",()->one);var duplicate=requests.get("one",()-> {throw new AssertionError("Duplicate work");});
        var second=requests.get("two",()->two);
        assertThrows(ExecutionException.class,()->requests.get("three",()->CompletableFuture.completedFuture("three")).get());
        one.complete("one");two.completeExceptionally(new IllegalStateException("offline"));
        assertEquals("one",first.get());assertEquals("one",duplicate.get());assertThrows(ExecutionException.class,second::get);
        assertEquals("two",requests.get("two",()->CompletableFuture.completedFuture("two")).get());
        assertEquals("three",requests.get("three",()->CompletableFuture.completedFuture("three")).get());
        assertEquals("new one",requests.get("one",()->CompletableFuture.completedFuture("new one")).get(),"Least recently used result is evicted");
        var expired=new RecentSearches<String,String>(1,java.time.Duration.ZERO);
        assertEquals("old",expired.get("key",()->CompletableFuture.completedFuture("old")).get());
        assertEquals("fresh",expired.get("key",()->CompletableFuture.completedFuture("fresh")).get());
    }
    private static void await(CountDownLatch latch) {
        try { if(!latch.await(5,TimeUnit.SECONDS)) throw new AssertionError("Test request was never released"); }
        catch(InterruptedException failure) { Thread.currentThread().interrupt();throw new AssertionError(failure); }
    }

    private static Card finishes(Card card,String... finishes) {
        card.setFinishes(List.of(finishes));
        if(!card.getFinishes().contains("nonfoil")) card.setPrice(null);
        return card;
    }

    @Test void foilOnlyAndEtchedOnlyPrintingsTypedBareResolveOffline() throws Exception {
        var etched=finishes(card("Etched","MPS","26"),"etched");etched.setFoilPrice(null);etched.setEtchedPrice("5.00");
        var service=new CardSearchService(new Catalog(finishes(card("Foil","SLD","60"),"foil"),etched),offline());
        assertEquals("Foil",service.lookup(CardCodeParser.parse("SLD 60")).get(2,TimeUnit.SECONDS).getName());
        var found=service.lookup(CardCodeParser.parse("MPS 26")).get(2,TimeUnit.SECONDS);
        assertFalse(CardSearchService.hasPrice(found,""),"Callers still see there is no normal price");
    }

    @Test void anUnpricedFoilOrEtchedOnlyCatalogCopyTriesTheLivePriceAndSurvivesBeingOffline() throws Exception {
        var foil=finishes(card("Foil","FDN","60"),"foil");foil.setFoilPrice(null);
        var etched=finishes(card("Etched","MPS","26"),"etched");etched.setFoilPrice(null);
        var live=finishes(card("Foil","FDN","60"),"foil");live.setFoilPrice("7.00");
        var api=new ScryfallApiService() {
            @Override public JSONObject makeApiCall(String url) throws ScryfallApiException {
                if(url.contains("/fdn/60")) return ProviderCardMapper.toJson(live);
                throw new ScryfallApiException("offline");
            }
        };
        var service=new CardSearchService(new Catalog(foil,etched),api);
        assertEquals("7.00",service.lookup(CardCodeParser.parse("FDN 60")).get(2,TimeUnit.SECONDS).getFoilPrice());
        assertEquals("Etched",service.lookup(CardCodeParser.parse("MPS 26")).get(2,TimeUnit.SECONDS).getName());
    }

    @Test void namesWithColonsOrQuotesAreSearchedLocallyAndExpressionsStayOnline() throws Exception {
        var urls=new ArrayList<String>();
        var api=new ScryfallApiService() {
            @Override public JSONObject makeApiCall(String url) { synchronized(urls) { urls.add(url); } return result(); }
        };
        var search=new CardSearchService(new Catalog(card("Summon: Anima","FIN","1"),card("Circle of Protection: Red","LEA","2"),
                card("\"Ach! Hans, Run!\"","UNH","3"),card("Lightning Bolt","LEA","4")),api);
        for(String name:List.of("Summon: Anima","Circle of Protection: Red","\"Ach! Hans, Run!\"","\"Ach! Ha")) {
            var found=search.search(name,"",false).get(2,TimeUnit.SECONDS);
            assertFalse(found.online(),name);assertEquals(1,found.total(),name);
        }
        assertTrue(urls.isEmpty());
        for(String query:List.of("t:creature","\"Lightning Bolt\"","!\"Lightning Bolt\"","o:\"draw a card\"","cmc >= 3"))
            assertTrue(search.search(query,"",false).get(2,TimeUnit.SECONDS).online(),query);
    }

    @Test void dottedAndHyphenatedAcronymsFindTheirCard() throws Exception {
        var search=new CardSearchService(new Catalog(card("B-I-N-G-O","UNH","1"),card("S.N.O.T.","UNH","2"),
                card("M.O.D.O.K.","MSH","3"),card("Big Game Hunter","PLC","4")),offline());
        for(var pair:List.of(new String[]{"B-I-N-G-O","B-I-N-G-O"},new String[]{"bingo","B-I-N-G-O"},new String[]{"S.N.O.T.","S.N.O.T."},
                new String[]{"M.O.D.O.K.","M.O.D.O.K."},new String[]{"modok","M.O.D.O.K."})) {
            var found=search.search(pair[0],"",false).get(2,TimeUnit.SECONDS);
            assertEquals(1,found.total(),pair[0]);assertEquals(pair[1],found.cards().getFirst().name());
        }
    }

    @Test void theAnthologySetFilterKeepsItsOwnPrinting() throws Exception {
        var search=new CardSearchService(new Catalog(card("Original","DD2","1"),card("Anthology","JVC","1")),offline());
        assertEquals("Anthology",search.search("1f","jvc",false).get().cards().getFirst().name());
        assertEquals("Anthology",search.search("JVCA 1","",false).get().cards().getFirst().name());
        assertEquals("Original",search.search("JVC 1","",false).get().cards().getFirst().name());
    }
}
