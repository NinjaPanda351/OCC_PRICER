package com.cardpricer.catalog;

import com.cardpricer.model.ProviderPrinting;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Immutable name postings share provider records with the exact-code catalog. */
public final class CardNameIndex {
    public record Matches(List<ProviderPrinting> cards,int total) {
        public Matches { cards=List.copyOf(cards); }
    }
    private record Name(String normalized,String text,List<ProviderPrinting> cards) {}
    private static final Pattern MARKS=Pattern.compile("\\p{M}+"), SEPARATORS=Pattern.compile("[^\\p{L}\\p{N}]+");
    /** The mark inside "S.N.O.T" or "B-I-N-G-O": a lone letter, a dot or hyphen, another lone letter. */
    private static final Pattern ACRONYM=Pattern.compile("(?<![\\p{L}\\p{N}])(\\p{L})[.-](?=\\p{L}(?![\\p{L}\\p{N}]))");
    private final List<Name> names;
    private final Map<String,int[]> postings;
    private final Map<String,List<ProviderPrinting>> byNumber;

    public CardNameIndex(Collection<ProviderPrinting> cards) {
        var grouped=new TreeMap<String,List<ProviderPrinting>>();
        var normalized=new HashMap<String,String>();
        for(var card:cards) grouped.computeIfAbsent(normalized.computeIfAbsent(card.name(),CardNameIndex::normalize),ignored->new ArrayList<>()).add(card);
        var entries=new ArrayList<Name>(grouped.size());var building=new HashMap<String,Ints>();
        var order=Comparator.comparing((ProviderPrinting c)->c.identity().set()).thenComparing(c->c.identity().collectorNumber())
                .thenComparing(c->c.identity().providerId());
        for(var entry:grouped.entrySet()) {
            entry.getValue().sort(order);int id=entries.size();
            String text="";
            for(var printing:entry.getValue()) if(!printing.searchText().isEmpty()) { text=" "+normalize(printing.searchText())+" ";break; }
            entries.add(new Name(entry.getKey(),text,List.copyOf(entry.getValue())));
            var grams=new HashSet<String>();
            for(int length=2;length<=3;length++) for(int i=0;i+length<=entry.getKey().length();i++) grams.add(entry.getKey().substring(i,i+length));
            for(String gram:grams) building.computeIfAbsent(gram,ignored->new Ints()).add(id);
        }
        var packed=new HashMap<String,int[]>(building.size());building.forEach((gram,ids)->packed.put(gram,ids.array()));
        names=List.copyOf(entries);postings=Map.copyOf(packed);
        var numbered=new HashMap<String,List<ProviderPrinting>>();
        for(var card:cards) numbered.computeIfAbsent(numberKey(card.identity().collectorNumber()),k->new ArrayList<>()).add(card);
        byNumber=numbered;
    }

    public Matches search(String text,String set,int limit) { return search(text,set,limit,0); }

    /** Like {@link #search(String,String,int)}, but skips the first {@code offset} printings so callers can page. */
    public Matches search(String text,String set,int limit,int offset) {
        if(offset<0) throw new IllegalArgumentException("Invalid card search offset");
        if(limit<1 || limit>200) throw new IllegalArgumentException("Invalid card search limit");
        String query=normalize(text);if(query.isEmpty()) return new Matches(List.of(),0);
        String[] terms=query.split(" ");int[] candidates=null;
        for(String term:terms) {
            int length=Math.min(3,term.length());if(length<2) continue;
            for(int i=0;i+length<=term.length();i++) {
                int[] ids=postings.get(term.substring(i,i+length));
                if(ids==null) return new Matches(List.of(),0);
                if(candidates==null || ids.length<candidates.length) candidates=ids;
            }
        }
        // Single-letter terms are allowed alongside a longer term, but never scan the full catalog for one letter.
        if(candidates==null) return new Matches(List.of(),0);
        var matched=new ArrayList<Name>();
        for(int id:candidates) {
            if(Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            var name=names.get(id);boolean matches=true;
            for(String term:terms) if(!name.normalized().contains(term)) { matches=false;break; }
            if(matches) matched.add(name);
        }
        matched.sort(Comparator.comparingInt((Name n)->rank(n.normalized(),query,terms)).thenComparing(Name::normalized));
        return collect(matched,set,limit,offset);
    }

    private static Matches collect(List<Name> matched,String set,int limit,int offset) {
        var results=new ArrayList<ProviderPrinting>(limit);int total=0;
        for(var name:matched) for(var card:name.cards()) if(set.isEmpty() || set.equalsIgnoreCase(card.identity().set())) {
            if(total++>=offset && results.size()<limit) results.add(card);
        }
        return new Matches(results,total);
    }

    /** Cards whose rules text starts a word with every typed word, in name order. */
    public Matches searchText(String text,String set,int limit,int offset) {
        checkPage(limit,offset);
        String query=normalize(text);
        if(query.length()<3) return new Matches(List.of(),0);
        String[] terms=query.split(" ");
        var matched=new ArrayList<Name>();
        for(var name:names) {
            if(Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            if(name.text().isEmpty()) continue;
            boolean all=true;
            for(String term:terms) if(!name.text().contains(" "+term)) { all=false;break; }
            if(all) matched.add(name);
        }
        return collect(matched,set,limit,offset);
    }

    private static final int FUZZY_NAMES=24;
    /** Names that share most of their letter groups with the typed text, closest first; forgives typos. */
    public Matches searchSimilar(String text,String set,int limit,int offset) {
        checkPage(limit,offset);
        String query=normalize(text);
        if(query.length()<4) return new Matches(List.of(),0);
        var grams=new HashSet<String>();
        for(int i=0;i+3<=query.length();i++) grams.add(query.substring(i,i+3));
        int[] shared=new int[names.size()];
        for(String gram:grams) {
            int[] ids=postings.get(gram);
            if(ids!=null) for(int id:ids) shared[id]++;
        }
        var scored=new ArrayList<int[]>();
        for(int id=0;id<shared.length;id++) {
            if(shared[id]<2) continue;
            int nameGrams=Math.max(1,names.get(id).normalized().length()-2);
            int score=shared[id]*1000/(grams.size()+nameGrams-shared[id]);
            if(score>=450) scored.add(new int[]{id,score});
        }
        scored.sort((a,b)->a[1]!=b[1] ? Integer.compare(b[1],a[1]) : names.get(a[0]).normalized().compareTo(names.get(b[0]).normalized()));
        var matched=new ArrayList<Name>();
        for(var entry:scored) { matched.add(names.get(entry[0]));if(matched.size()==FUZZY_NAMES) break; }
        return collect(matched,set,limit,offset);
    }

    /** The leading digits of a collector number without zeros: "0116", "116" and "116★" all share "116". */
    static String numberKey(String collectorNumber) {
        int end=0;while(end<collectorNumber.length() && Character.isDigit(collectorNumber.charAt(end))) end++;
        int start=0;while(start<end-1 && collectorNumber.charAt(start)=='0') start++;
        return collectorNumber.substring(start,end);
    }

    /** Printings with this collector number (zeros ignored; a letter suffix must match), by set, optionally one rarity letter. */
    public Matches searchNumber(String number,String set,String rarityLetter,int limit,int offset) {
        checkPage(limit,offset);
        String key=numberKey(number);if(key.isEmpty()) return new Matches(List.of(),0);
        int run=0;while(run<number.length() && Character.isDigit(number.charAt(run))) run++;
        String suffix=number.substring(run).toLowerCase(Locale.ROOT);
        var found=new ArrayList<ProviderPrinting>();
        for(var card:byNumber.getOrDefault(key,List.of())) {
            if(!set.isEmpty() && !set.equalsIgnoreCase(card.identity().set())) continue;
            if(!rarityLetter.isEmpty() && !card.rarity().toLowerCase(Locale.ROOT).startsWith(rarityLetter)) continue;
            if(!suffix.isEmpty() && !card.identity().collectorNumber().toLowerCase(Locale.ROOT).endsWith(suffix)) continue;
            found.add(card);
        }
        found.sort(Comparator.comparing((ProviderPrinting c)->c.identity().set()).thenComparing(c->c.identity().collectorNumber()));
        int from=Math.min(offset,found.size()),to=Math.min(found.size(),from+limit);
        return new Matches(found.subList(from,to),found.size());
    }

    private static void checkPage(int limit,int offset) {
        if(offset<0) throw new IllegalArgumentException("Invalid card search offset");
        if(limit<1 || limit>200) throw new IllegalArgumentException("Invalid card search limit");
    }
    private static int rank(String name,String query,String[] terms) {
        if(name.equals(query)) return 0;
        if(name.startsWith(query)) return 1;
        for(String term:terms) if(!name.startsWith(term) && !name.contains(" "+term)) return 3;
        return 2;
    }
    public static String normalize(String value) {
        String plain=normalizeAscii(value);
        if(plain!=null) return plain;
        String text=MARKS.matcher(Normalizer.normalize(value,Normalizer.Form.NFKD)).replaceAll("").toLowerCase(Locale.ROOT);
        text=ACRONYM.matcher(text).replaceAll("$1");
        return SEPARATORS.matcher(text.replace("'","").replace("’","")).replaceAll(" ").trim();
    }
    /** One pass for the usual plain name; null when it needs the full Unicode and acronym rules. */
    private static String normalizeAscii(String value) {
        var out=new StringBuilder(value.length());boolean gap=false;
        for(int i=0;i<value.length();i++) {
            char c=value.charAt(i);
            if(c>=128 || c=='.' || c=='-') return null;
            if(c>='A' && c<='Z') c+=32;
            if(c>='a' && c<='z' || c>='0' && c<='9') {
                if(gap && !out.isEmpty()) out.append(' ');
                out.append(c);gap=false;
            } else if(c!='\'') gap=true;
        }
        return out.toString();
    }
    private static final class Ints {
        private int[] values=new int[4];private int size;
        void add(int value) { if(size==values.length) values=Arrays.copyOf(values,size*2);values[size++]=value; }
        int[] array() { return Arrays.copyOf(values,size); }
    }
}
