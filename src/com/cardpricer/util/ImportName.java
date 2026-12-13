package com.cardpricer.util;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** The POS import name for a trade: MMddyy, "MTG", trader initials, customer initials. */
public final class ImportName {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMddyy", Locale.ROOT);

    private ImportName() {}

    public static String of(LocalDate tradeDate, String trader, String customer) {
        return tradeDate.format(DATE) + "MTG" + initials(trader) + initials(customer);
    }

    /** First and last name initials, or the first two letters of a single name. */
    static String initials(String name) {
        // Old receipts record a missing name as "Unknown" or "N/A".
        if (name == null || name.equalsIgnoreCase("Unknown") || name.equalsIgnoreCase("N/A")) return "";
        List<String> words = Arrays.stream(name.split("\\s+"))
                .map(word -> word.replaceAll("[^\\p{L}]", ""))
                .filter(word -> !word.isEmpty()).toList();
        if (words.isEmpty()) return "";
        String first = words.getFirst();
        String letters = words.size() > 1 ? first.substring(0, 1) + words.getLast().substring(0, 1)
                : first.substring(0, Math.min(2, first.length()));
        return letters.toUpperCase(Locale.ROOT);
    }
}
