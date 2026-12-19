package com.cardpricer.util;

import com.cardpricer.model.ParsedCode;
import java.util.Locale;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;

/** Static utility for parsing and formatting user-typed card codes. */
public final class CardCodeParser {
    private static final Pattern CODE = Pattern.compile(
            "(?i)^([a-z0-9]{2,8}) (?:([a-z0-9]{2,8})[ -])?(\\d+[a-z0-9★†φΦ.*-]*)(?: ([fes]))?$");
    /** Numbers such as "ab319" or "2024-5"; accepted only when the catalog has that printing. */
    private static final Pattern LITERAL = Pattern.compile(
            "(?i)^([a-z0-9]{2,8}) (?:(?<=plst )([a-z0-9]{2,8}) )?([a-z0-9★†φΦ.*-]+)(?: ([fes]))?$");
    private static final Pattern CONDITION_SUFFIX = Pattern.compile("(?i)(.*\\S)\\s+(nm|lp|mp|hp|dmg)\\s*");

    /**
     * Splits "tdm 1 lp" into {@code "tdm 1"} and {@code "LP"}. The condition is {@code ""} when none is typed.
     */
    public static String[] splitCondition(String typed) {
        var match = CONDITION_SUFFIX.matcher(typed);
        return match.matches()
                ? new String[]{match.group(1).trim(), match.group(2).toUpperCase(Locale.ROOT)}
                : new String[]{typed.trim(), ""};
    }

    /** Far longer than any real code; the patterns backtrack quadratically on long digit runs. */
    private static final int MAX_LENGTH = 64;
    private static volatile BiPredicate<String,String> catalog = (set,number) -> false;

    private CardCodeParser() {}

    /** Lets the card catalog say which (provider set, collector number) printings really exist. */
    public static BiPredicate<String,String> useCatalog(BiPredicate<String,String> printings) {
        var previous=catalog;
        catalog=printings;
        return previous;
    }

    /**
     * Parses input like "TDM 3f", "PEOE 210sf", or "PIP 882s" into a ParsedCode.
     * An explicitly separated finish preserves every character of the collector number.
     * A catalog printing numbered like the whole text ("UST 165e") wins over reading a finish off its end.
     * Returns {@code null} if the input cannot be parsed.
     */
    public static ParsedCode parse(String input) {
        if (input==null || input.isBlank()) return null;
        String text=input.trim().replaceAll("\\s+", " ");
        if (text.length()>MAX_LENGTH) return null;
        text=text.replaceFirst("(?i)^(40k)(?=\\d)", "$1 ");
        // Split glued "war13jf", but leave a spaced set code such as "TMH3 29" or "TDD1 T3" alone.
        if (!CODE.matcher(text).matches()) {
            var literal=catalogOnly(text);
            if (literal!=null) return literal;
            text=text.replaceFirst("(?i)^([a-z]{3,8})(?=\\d)", "$1 ");
        }
        var match=CODE.matcher(text);
        if (!match.matches() || match.group(2)!=null && !"plst".equalsIgnoreCase(match.group(1)))
            return catalogOnly(text);
        String set=match.group(1), prefix=match.group(2), number=match.group(3), finish=match.group(4);
        String providerSet=typedSet(set);
        if (finish==null) {
            finish="";
            // In set promos, a bare numeric s suffix belongs to the prerelease
            // collector number. In 210sf only the final f selects the finish.
            boolean prereleaseNumber=isPromoSet(prefix==null ? set : prefix) && number.matches("(?i)\\d+s");
            if (!prereleaseNumber && number.matches("(?i).+[fes]$") && !exists(providerSet,normalize(providerSet,prefix,number))) {
                finish=number.substring(number.length()-1);
                number=number.substring(0,number.length()-1);
            }
        }
        return forLookup(providerSet,normalize(providerSet,prefix,number),finish);
    }

    private static ParsedCode catalogOnly(String text) {
        var match=LITERAL.matcher(text);
        if (!match.matches()) return null;
        String set=match.group(1), prefix=match.group(2), number=match.group(3), finish=match.group(4);
        String providerSet=typedSet(set), full=normalize(providerSet,prefix,number);
        if (exists(providerSet,full)) return forLookup(providerSet,full,finish==null ? "" : finish);
        if (finish!=null || !number.matches("(?i).+[fes]$")) return null;
        full=normalize(providerSet,prefix,number.substring(0,number.length()-1));
        return exists(providerSet,full) ? forLookup(providerSet,full,number.substring(number.length()-1)) : null;
    }

    /** Printed leading zeros are dropped unless they are part of a real number ("WC00 00" beside "WC00 0"). */
    private static String normalize(String providerSet,String prefix,String number) {
        String result=number.toLowerCase(Locale.ROOT);
        if (!(result.startsWith("00") && exists(providerSet,result))) result=result.replaceFirst("^0+(?=\\d)","");
        int dash=result.indexOf('-');
        if (prefix==null && dash>0 && "plst".equals(providerSet)) { prefix=result.substring(0,dash); result=result.substring(dash+1); }
        return prefix==null ? result : prefix.toUpperCase(Locale.ROOT)+"-"+result;
    }

    private static boolean exists(String providerSet,String number) {
        return catalog.test(providerSet,CollectorNumberCodes.forLookup(providerSet,number));
    }

    /** Typed codes are the shop's: JVC means the original deck (dd2), JVCA the anthology reprint (jvc). */
    private static String typedSet(String set) {
        return "jvca".equalsIgnoreCase(set) ? "jvc" : SetList.toScryfallCode(set);
    }

    /** Builds a lookup from separate fields, preserving markers and the known 40K surge numbering. */
    public static ParsedCode forLookup(String set,String number,String finish) {
        // "jvc" arrives here from parse (JVCA) and from deck exports, which use Scryfall codes.
        String providerSet="jvc".equalsIgnoreCase(set) ? "jvc" : SetList.toScryfallCode(set);
        number=CollectorNumberCodes.forLookup(providerSet,number);
        String selectedFinish=finish.toUpperCase(Locale.ROOT);
        // 40K's surge cards have their own star-numbered records (129 -> 129★).
        // Other sets such as PIP use plain numbers for their surge printings.
        if ("40k".equals(providerSet) && "S".equals(selectedFinish) && number.matches("\\d+")) number+="★";
        return new ParsedCode(providerSet,number,selectedFinish);
    }

    private static boolean isPromoSet(String set) {
        String normalized=SetList.fromScryfallCode(set);
        return normalized.startsWith("P") && !SetList.isValidSetCode(normalized)
                && SetList.isValidSetCode(SetList.fromScryfallCode(normalized.substring(1)));
    }

    /** Formats a ParsedCode without changing its collector number or finish on the next parse. */
    public static String format(ParsedCode code) {
        if ("40k".equalsIgnoreCase(code.setCode) && "S".equalsIgnoreCase(code.finish)
                && code.collectorNumber.matches("\\d+★"))
            return "40K " + code.collectorNumber.substring(0,code.collectorNumber.length()-1) + "s";
        String number=CollectorNumberCodes.forEntry(code.setCode,code.collectorNumber);
        StringBuilder formatted = new StringBuilder("jvc".equalsIgnoreCase(code.setCode) ? "JVCA" : code.setCode.toUpperCase(Locale.ROOT))
                .append(' ').append(number);

        if (!code.finish.isEmpty()) {
            // Keep ordinary 3f/3e/3s codes compact; separate marked numbers and
            // promo surge requests so Enter cannot reinterpret part of the code.
            if (!code.collectorNumber.matches("\\d+") || ("S".equalsIgnoreCase(code.finish) && isPromoSet(code.setCode))
                    || exists(code.setCode,code.collectorNumber+code.finish.toLowerCase(Locale.ROOT)))
                formatted.append(' ');
            formatted.append(code.finish.toLowerCase(Locale.ROOT));
        }

        return formatted.toString();
    }

    /** Capitalizes the first letter of a string. */
    public static String capitalize(String str) {
        if (str == null || str.isEmpty()) return str;
        return str.substring(0, 1).toUpperCase() + str.substring(1);
    }
}
