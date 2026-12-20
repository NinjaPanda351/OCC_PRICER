package com.cardpricer.catalog;

import com.cardpricer.service.SearchTasks;
import com.cardpricer.exception.ScryfallApiException;
import com.cardpricer.model.*;
import com.cardpricer.util.CardCodeParser;
import com.cardpricer.util.VintageUtil;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/** Local names/codes first, with bounded cached provider fallbacks. No Swing or mutable cached cards. */
public final class CardSearchService {
    public static final int TYPING_DELAY_MS=125;
    public record Result(List<ProviderPrinting> cards,int total,boolean online,String suggestedFinish) {
        public Result { cards=List.copyOf(cards); }
    }
    private record Query(String text,String set,long generation,boolean online,int offset,int limit) {}
    /** Default and maximum page sizes; Scryfall returns at most this many cards per request. */
    public static final int DEFAULT_LIMIT=50,MAX_LIMIT=200,ONLINE_PAGE=175;
    private record Code(String set,String number,long generation) {}
    // A colon followed by a space is a card name ("Summon: Anima"), not a Scryfall keyword.
    private static final Pattern ADVANCED=Pattern.compile("(?:^|\\s|\\()[!-]?[\\w]+(?::(?=\\S)|\\s*[<>=])|\\b(?:OR|AND|NOT)\\b|^[!/\"]");
    private final CardRepository catalog;
    private final ScryfallApiService api;
    private final RecentSearches<Query,Result> searches=new RecentSearches<>(64,Duration.ofMinutes(5));
    private final RecentSearches<Code,ProviderPrinting> lookups=new RecentSearches<>(128,Duration.ofMinutes(5));

    public CardSearchService(CardRepository catalog,ScryfallApiService api) { this.catalog=catalog;this.api=api; }
    boolean serves(CardRepository repository) { return catalog==repository; }
    public static boolean advanced(String query) { return ADVANCED.matcher(query).find(); }

    public CompletableFuture<Result> search(String text,String set,boolean online) { return search(text,set,online,0,DEFAULT_LIMIT); }

    /** One page of results starting at {@code offset}; callers advance by the number of cards they received. */
    public CompletableFuture<Result> search(String text,String set,boolean online,int offset,int limit) {
        String query=text.trim(),filter=VintageUtil.resolveSetAlias(set.trim()).toLowerCase(Locale.ROOT);
        if(query.codePointCount(0,query.length())<2) return CompletableFuture.completedFuture(new Result(List.of(),0,false,null));
        if(offset<0 || limit<1 || limit>MAX_LIMIT) throw new IllegalArgumentException("Invalid search page");
        // Some card names start with a quote ('"Ach! Hans, Run!"'), so those are tried locally first.
        boolean remote=online || advanced(query) && !query.startsWith("\"");
        var key=new Query(query,filter,catalog.generation(),remote,offset,limit);
        return searches.get(key,()-> {
            if(remote) return SearchTasks.online(()->online(query,filter,offset,limit));
            return SearchTasks.local(()->local(query,filter,offset,limit)).thenCompose(result -> result.total()>0
                    ? CompletableFuture.completedFuture(result) : SearchTasks.online(()->online(query,filter,offset,limit)));
        });
    }

    private Result local(String query,String set,int offset,int limit) {
        if(query.startsWith("\"")) return quotedName(query,set,offset,limit);
        var code=code(query,set);
        if(code!=null && (set.isEmpty() || set.equalsIgnoreCase(code.setCode))) {
            var exact=catalog.lookup(code.setCode,code.collectorNumber);
            if(exact.isPresent()) return new Result(offset==0 ? List.of(ProviderPrinting.from(exact.get())) : List.of(),1,false,code.finish);
        }
        if(catalog instanceof SearchableCardRepository names && names.isLoaded()) {
            var found=names.searchNames(query,set,limit,offset);
            if(found.total()==0 && set.isEmpty()) {
                // "3ed light bo": a set code or name before (or after) a partial card name.
                var split=withSetWords(names,query,limit,offset);
                if(split!=null) found=split;
            }
            if(found.total()==0) {
                // The line printed on the card ("C 0116", "ONE 0116 EN"), then rules text, then a typo-tolerant name.
                var line=printedLine(query);
                if(line!=null) found=names.searchNumber(line.number(),line.set().isEmpty() ? set : VintageUtil.resolveSetAlias(line.set()).toLowerCase(Locale.ROOT),line.rarity(),limit,offset);
            }
            if(found.total()==0) found=names.searchText(query,set,limit,offset);
            if(found.total()==0) found=names.searchSimilar(query,set,limit,offset);
            return new Result(found.cards(),found.total(),false,null);
        }
        return new Result(List.of(),0,false,null);
    }

    /** Only names containing the text quotes and all; anything else quoted is a Scryfall expression. */
    private Result quotedName(String query,String set,int offset,int limit) {
        if(catalog instanceof SearchableCardRepository names && names.isLoaded()) {
            var found=names.searchNames(query,set,limit,offset);
            String typed=query.toLowerCase(Locale.ROOT);
            if(found.cards().stream().anyMatch(card->card.name().toLowerCase(Locale.ROOT).contains(typed)))
                return new Result(found.cards(),found.total(),false,null);
        }
        return new Result(List.of(),0,false,null);
    }

    /** A collector number with the other things printed beside it on a card. */
    record PrintedLine(String number,String rarity,String set) {}
    private static final Pattern PRINTED_NUMBER=Pattern.compile("(?i)[o0]*(\\d+)([a-z★†]?)");
    /**
     * Reads "C 0116", "o116", "ONE 0116 EN" or "116/271 R": zeros (or a letter O for one) before the number are dropped,
     * a lone c/u/r/m/s is the rarity, "en" is the language, and one other short word is the set.
     * Returns {@code null} unless there is exactly one number and nothing else that looks like a card name.
     */
    static PrintedLine printedLine(String query) {
        if(query.length()>64) return null; // The number pattern is quadratic on long runs of zeros.
        String number=null,rarity="",set="";
        for(String word:query.toLowerCase(Locale.ROOT).replaceAll("[•·|]"," ").split("[\\s/]+")) {
            if(word.isEmpty() || word.equals("en")) continue;
            var match=PRINTED_NUMBER.matcher(word);
            if(match.matches() && !(word.length()==1 && !Character.isDigit(word.charAt(0)))) {
                if(number!=null) { if(!word.matches("\\d+")) return null;continue; } // "116/271": the second is the set size
                number=match.group(1).replaceFirst("^0+(?=\\d)","")+match.group(2);
            }
            else if(word.length()==1 && "curmsb".contains(word) && rarity.isEmpty()) rarity=word;
            else if(set.isEmpty() && word.matches("[a-z0-9]{2,6}")) set=word;
            else return null;
        }
        return number==null ? null : new PrintedLine(number,rarity,set);
    }

    /** Tries leading words, then trailing words, as a set code or name; returns the first split that finds cards. */
    private static CardNameIndex.Matches withSetWords(SearchableCardRepository names,String query,int limit,int offset) {
        String[] words=query.trim().split("\\s+");
        for(int count=1;count<=3 && count<words.length;count++) {
            var found=trySet(names,String.join(" ",Arrays.copyOfRange(words,0,count)),String.join(" ",Arrays.copyOfRange(words,count,words.length)),limit,offset);
            if(found!=null) return found;
        }
        for(int count=1;count<=2 && count<words.length;count++) {
            var found=trySet(names,String.join(" ",Arrays.copyOfRange(words,words.length-count,words.length)),
                    String.join(" ",Arrays.copyOfRange(words,0,words.length-count)),limit,offset);
            if(found!=null) return found;
        }
        return null;
    }
    private static CardNameIndex.Matches trySet(SearchableCardRepository names,String setWords,String name,int limit,int offset) {
        if(name.codePointCount(0,name.length())<2) return null;
        String set=VintageUtil.resolveSetAlias(setWords).toLowerCase(Locale.ROOT);
        if(set.length()>6 && set.equals(setWords.toLowerCase(Locale.ROOT))) return null; // not a code or known alias
        var found=names.searchNames(name,set,limit,offset);
        return found.total()>0 ? found : null;
    }

    /** Like {@link #lookupExact}, but "180f" also finds a foil that only exists as 180★. */
    public CompletableFuture<Card> lookup(ParsedCode parsed) {
        String set=parsed.setCode,number=parsed.collectorNumber,finish=parsed.finish;
        var exact=lookupExact(parsed);
        if(!mayBeStar(number,finish)) return exact;
        return exact.handle((card,error)-> {
            if(error==null && !lacks(card,finish)) return exact;
            return lookupExact(new ParsedCode(set,number+"★",finish))
                    .handle((star,starError)->starError==null && !lacks(star,finish) ? CompletableFuture.completedFuture(star) : exact)
                    .thenCompose(chosen->chosen);
        }).thenCompose(chosen->chosen);
    }

    /**
     * The same rule for callers that fetch on their own thread.
     *
     * @param plain the card found under the typed number, or {@code null} if there is none
     * @param find  looks up another collector number in the same set, returning {@code null} if absent
     */
    public static Card preferStar(Card plain,ParsedCode code,java.util.function.Function<String,Card> find) {
        if(!mayBeStar(code.collectorNumber,code.finish) || plain!=null && !lacks(plain,code.finish)) return plain;
        Card star=find.apply(code.collectorNumber+"★");
        return star!=null && !lacks(star,code.finish) ? star : plain;
    }

    private static boolean mayBeStar(String number,String finish) {
        return number.matches("\\d+") && ("F".equals(finish) || "E".equals(finish));
    }

    /** Whether this printing does not come in the finish; a missing price alone does not count. */
    private static boolean lacks(Card card,String finish) {
        if(card.getFinishes().isEmpty()) return !hasPrice(card,finish);
        return !card.getFinishes().contains("E".equals(finish) ? "etched" : "foil");
    }

    private CompletableFuture<Card> lookupExact(ParsedCode parsed) {
        // Capture mutable ParsedCode fields before dispatching.
        var code=new Code(VintageUtil.resolveSetAlias(parsed.setCode).toLowerCase(Locale.ROOT),parsed.collectorNumber,catalog.generation());
        String finish=parsed.finish;
        return SearchTasks.local(()->catalog.lookup(code.set(),code.number())).thenCompose(found -> {
            // A foil-only or etched-only printing typed bare is still that card; the caller sees it has no normal price.
            // Only a price for that printed finish makes the catalog copy enough; otherwise it is the offline fallback.
            if(found.isPresent() && hasPrice(found.get(),printedFinish(found.get(),finish))) return CompletableFuture.completedFuture(found.get().copy());
            var live=lookups.get(code,()->SearchTasks.online(()-> {
                try { return ProviderPrinting.from(api.fetchCard(code.set(),code.number())); }
                catch(ScryfallApiException failure) { throw new CompletionException(failure); }
            })).thenApply(ProviderPrinting::toCard);
            if(found.isPresent() && finish.isEmpty() && lacksNormal(found.get())) return live.exceptionally(failure->found.get().copy());
            return live;
        });
    }
    private static boolean lacksNormal(Card card) {
        if(card.getFinishes().isEmpty()) return !card.hasNormalPrice() && (card.hasFoilPrice() || card.hasEtchedPrice());
        return !card.getFinishes().contains("nonfoil");
    }

    /** A foil-only or etched-only printing typed without a suffix means that finish, never non-foil. */
    public static String printedFinish(Card card,String typed) {
        var finishes=card.getFinishes();
        if(!typed.isEmpty() || finishes.isEmpty() || finishes.contains("nonfoil")) return typed;
        return finishes.contains("foil") ? "F" : finishes.contains("etched") ? "E" : typed;
    }
    public static boolean hasPrice(Card card,String finish) {
        return switch(finish) { case "E"->card.hasEtchedPrice();case "F","S"->card.hasFoilPrice();default->card.hasNormalPrice(); };
    }

    private Result online(String query,String set,int offset,int limit) {
        try {
            var code=advanced(query) ? null : code(query,set);
            if(code!=null && offset==0 && (set.isEmpty() || set.equalsIgnoreCase(code.setCode))) {
                try { return new Result(List.of(ProviderPrinting.from(api.fetchCard(code.setCode,code.collectorNumber))),1,true,code.finish); }
                catch(ScryfallApiException failure) { if(failure.statusCode()!=404) throw failure; }
            }
            try { return queryOnline(query,set,offset,limit); }
            catch(ScryfallApiException failure) {
                if(failure.statusCode()!=404) throw failure;
                if(advanced(query)) return new Result(List.of(),0,true,null);
                try {
                    var found=api.parseCardFromJson(api.makeApiCall("https://api.scryfall.com/cards/named?fuzzy="+encode(query)));
                    // The fuzzy endpoint picks one printing. Resolve the name again if a set was requested.
                    if(!set.isEmpty()) return queryOnline("!\""+found.getName().replace("\\","\\\\").replace("\"","\\\"")+"\"",set,offset,limit);
                    return new Result(List.of(ProviderPrinting.from(found)),1,true,null);
                } catch(ScryfallApiException fuzzyFailure) {
                    if(fuzzyFailure.statusCode()==404) return new Result(List.of(),0,true,null);
                    throw fuzzyFailure;
                }
            }
        } catch(ScryfallApiException failure) { throw new CompletionException(failure); }
    }
    private Result queryOnline(String query,String set,int offset,int limit) throws ScryfallApiException {
        String expression=set.isEmpty() ? query : "("+query+") set:"+set;
        int page=offset/ONLINE_PAGE+1,start=offset%ONLINE_PAGE;
        var response=api.makeApiCall("https://api.scryfall.com/cards/search?q="+encode(expression)+"&unique=prints"+(page>1 ? "&page="+page : ""));
        var data=response.optJSONArray("data");var cards=new ArrayList<ProviderPrinting>();
        if(data!=null) for(int i=start;i<Math.min(start+limit,data.length());i++) cards.add(ProviderPrinting.from(api.parseCardFromJson(data.getJSONObject(i))));
        return new Result(cards,response.optInt("total_cards",cards.size()),true,null);
    }
    private static String encode(String text) { return URLEncoder.encode(text,StandardCharsets.UTF_8); }
    private static ParsedCode code(String text,String set) {
        // With a set filter the text may be just the number. The filter holds Scryfall codes, where jvc is JVCA.
        if(!set.isEmpty() && text.length()<=64 && text.matches("(?i)[a-z★†φ.*-]{0,8}\\d[a-z0-9★†φ.*-]*(?: [fes])?")) {
            var numbered=CardCodeParser.parse(("jvc".equals(set) ? "jvca" : set)+" "+text);
            if(numbered!=null) return numbered;
        }
        return CardCodeParser.parse(text);
    }
}
