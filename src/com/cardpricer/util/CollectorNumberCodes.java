package com.cardpricer.util;

import java.util.Locale;

/** Keyboard aliases at the entry/export boundary; stored printing identities stay exact. */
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

    /** Export codes never contain a star; WAR Japanese art and 40K surge keep their own letters. */
    public static String inventoryCode(String set, String number, String finish) {
        String code = SetList.fromScryfallCode(set);
        if ("40K".equals(code) && number.matches("\\d+★")
                && ("F".equalsIgnoreCase(finish) || "S".equalsIgnoreCase(finish)))
            return code + " " + number.substring(0, number.length() - 1)
                    + (finish.equals(finish.toLowerCase(Locale.ROOT)) ? "s" : "S");
        if ("PLST".equals(code)) {
            int separator = number.indexOf('-');
            if (separator > 0)
                return inventoryCode(number.substring(0, separator), number.substring(separator + 1), finish);
        }
        return code + " " + forEntry(set, number).replace("*", "") + finish;
    }
}
