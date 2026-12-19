package com.cardpricer.util;

/** Keyboard aliases at the entry boundary; stored printing identities stay exact. POS stock codes live in StockCodePolicy. */
public final class CollectorNumberCodes {
    private CollectorNumberCodes() {}

    public static String forLookup(String set, String number) {
        String result = number.replaceAll("(?i)star", "★").replace('*', '★');
        int separator = result.indexOf('-');
        if ("plst".equalsIgnoreCase(set) && separator > 0)
            return result.substring(0,separator+1) + forLookup(result.substring(0,separator),result.substring(separator+1));
        if ("war".equalsIgnoreCase(SetList.toScryfallCode(set)) && result.matches("(?i)\\d+j"))
            result = result.substring(0, result.length() - 1) + "★";
        return result;
    }

    public static String forEntry(String set, String number) {
        int separator = number.indexOf('-');
        if ("plst".equalsIgnoreCase(set) && separator > 0)
            return number.substring(0,separator+1) + forEntry(number.substring(0,separator),number.substring(separator+1));
        if ("war".equalsIgnoreCase(SetList.toScryfallCode(set)) && number.matches("\\d+★"))
            return number.substring(0, number.length() - 1) + "j";
        return number.replace('★', '*');
    }
}
