package com.cardpricer.service;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.*;

/**
 * Turns what the person typed in the History search box into SQL conditions on {@code history_listing h}.
 *
 * <p>Plain words must all appear somewhere in the receipt, customer, team member or date (in any order);
 * {@code "quoted text"} must appear exactly; a leading {@code -} excludes. Field terms narrow further:
 * {@code customer:smith trader:ana payment:check date:2026-12 after:2026-12-01 before:2026-12-31
 * total>100 total<=500 cards>=20 price:fallback price:tcgplayer}.
 */
final class HistoryQuery {
    private static final Pattern TERM = Pattern.compile("(-?)(?:([a-z]+)(>=|<=|:|=|>|<))?(\"[^\"]*\"|\\S+)", Pattern.CASE_INSENSITIVE);
    private static final Set<String> TEXT_FIELDS = Set.of("customer", "trader", "payment", "date", "after", "before", "price");
    private static final Set<String> NUMBER_FIELDS = Set.of("total", "cards");

    private HistoryQuery() {}

    /** Appends {@code AND ...} conditions to {@code where} and their arguments to {@code args}. */
    static void append(String query, StringBuilder where, List<Object> args) {
        var matcher = TERM.matcher(query.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            boolean negate = !matcher.group(1).isEmpty();
            String field = matcher.group(2), operator = matcher.group(3), value = unquote(matcher.group(4));
            if (value.isBlank()) continue;
            String condition = field == null ? null : field(field, operator, value, args);
            if (condition == null) {
                // Not a field term (or an unknown one such as "10:30"): search the whole token as text.
                String text = field == null ? value : field + operator + value;
                condition = text(text, args);
            }
            where.append(negate ? " AND NOT " : " AND ").append(condition);
        }
    }

    private static String unquote(String token) {
        return token.length() >= 2 && token.startsWith("\"") && token.endsWith("\"") ? token.substring(1, token.length() - 1).trim() : token;
    }

    private static String text(String value, List<Object> args) {
        if (value.codePointCount(0, value.length()) >= 3) {
            args.add("\"" + value.replace("\"", "\"\"") + "\"");
            return "h.source IN (SELECT e.source FROM history_search JOIN history_entries e ON e.rowid=history_search.rowid WHERE history_search MATCH ?)";
        }
        args.add(value);
        return "h.source IN (SELECT source FROM history_entries WHERE instr(search_text,?)>0)";
    }

    private static String field(String field, String operator, String value, List<Object> args) {
        if (TEXT_FIELDS.contains(field) && (operator.equals(":") || operator.equals("="))) {
            switch (field) {
                case "customer", "trader" -> {
                    args.add(value);
                    return "h.source IN (SELECT source FROM history_entries WHERE instr(lower(json_extract(metadata,'$." + field + "')),?)>0)";
                }
                case "price" -> {
                    String flag = switch (value) { case "fallback" -> " fallback "; case "tcgplayer", "tcg" -> " tcgplayer "; default -> null; };
                    if (flag == null) return null;
                    args.add(flag);
                    return "instr(h.price_flags,?)>0";
                }
                case "payment" -> { args.add(value); return "instr(h.payment,?)>0"; }
                case "date" -> { args.add(value + "%"); return "h.date LIKE ?"; }
                case "after" -> { args.add(value); return "substr(h.date,1,10)>=?"; }
                default -> { args.add(value); return "substr(h.date,1,10)<=?"; }
            }
        }
        if (NUMBER_FIELDS.contains(field)) {
            String sql = switch (operator) { case ">" -> ">"; case ">=" -> ">="; case "<" -> "<"; case "<=" -> "<="; default -> "="; };
            try {
                var number = new BigDecimal(value.replace("$", "").replace(",", ""));
                if (field.equals("total")) { args.add(number.movePointRight(2).longValue()); return "h.total_cents" + sql + "?"; }
                args.add(number.longValue());
                return "h.cards" + sql + "?";
            } catch (NumberFormatException notANumber) { return null; }
        }
        return null;
    }
}
