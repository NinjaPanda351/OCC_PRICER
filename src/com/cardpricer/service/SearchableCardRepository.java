package com.cardpricer.service;

public interface SearchableCardRepository extends CardRepository {
    boolean isLoaded();
    /** Printings whose collector number is {@code number} (leading zeros ignored), optionally in a set and rarity. */
    default CardNameIndex.Matches searchNumber(String number,String set,String rarityLetter,int limit,int offset) { return new CardNameIndex.Matches(java.util.List.of(),0); }
    /** Cards whose type line or rules text contains the typed words. */
    default CardNameIndex.Matches searchText(String text,String set,int limit,int offset) { return new CardNameIndex.Matches(java.util.List.of(),0); }
    /** Cards with a similar name, for typos. */
    default CardNameIndex.Matches searchSimilar(String text,String set,int limit,int offset) { return new CardNameIndex.Matches(java.util.List.of(),0); }
    CardNameIndex.Matches searchNames(String query,String set,int limit);
    /** One page of printings; repositories with an index override this to avoid over-fetching. */
    default CardNameIndex.Matches searchNames(String query,String set,int limit,int offset) {
        if(offset==0) return searchNames(query,set,limit);
        var all=searchNames(query,set,Math.min(200,limit+offset));
        int from=Math.min(offset,all.cards().size()),to=Math.min(all.cards().size(),from+limit);
        return new CardNameIndex.Matches(all.cards().subList(from,to),all.total());
    }
}
