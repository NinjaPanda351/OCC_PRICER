package com.cardpricer.service;

public interface SearchableCardRepository extends CardRepository {
    boolean isLoaded();
    CardNameIndex.Matches searchNames(String query,String set,int limit);
    /** One page of printings; repositories with an index override this to avoid over-fetching. */
    default CardNameIndex.Matches searchNames(String query,String set,int limit,int offset) {
        if(offset==0) return searchNames(query,set,limit);
        var all=searchNames(query,set,Math.min(200,limit+offset));
        int from=Math.min(offset,all.cards().size()),to=Math.min(all.cards().size(),from+limit);
        return new CardNameIndex.Matches(all.cards().subList(from,to),all.total());
    }
}
