package com.cardpricer.service;

import com.cardpricer.model.Card;
import com.cardpricer.model.Finish;
import com.cardpricer.model.TradeItem;
import com.cardpricer.util.CollectorNumberCodes;
import com.cardpricer.util.SetList;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The one mapping from a printing and finish to the store's POS stock code. Every exporter uses it,
 * so the same printing always receives the same code. It never changes the received printing or its price.
 * Finish letters are uppercase (the POS ignores case); the policy is the OCC profile, version {@link #VERSION}.
 */
public final class StockCodePolicy {
    public static final String VERSION = "occ-v1";
    private static final Pattern PROMO_NUMBER = Pattern.compile("(?i)^([0-9]+)(?:[ps]★?|★)?$");

    public record StockCode(String code, boolean promoAlias) {}

    private StockCodePolicy() {}

    public static StockCode of(Card card, Finish finish) {
        String set = SetList.fromScryfallCode(card.getSetCode());
        String number = card.getCollectorNumber();
        // Only P-prefixed versions of known base sets are set promos. PLST, PIP,
        // PCY and standalone promotional sets keep their existing identifiers.
        if (set.startsWith("P") && !SetList.isValidSetCode(set)) {
            String base = SetList.fromScryfallCode(set.substring(1));
            var match = PROMO_NUMBER.matcher(number);
            if (SetList.isValidSetCode(base) && match.matches())
                return new StockCode(base + " " + match.group(1) + "F", true);
        }
        return new StockCode(plain(set, number, finish), false);
    }

    public static StockCode of(TradeItem item) {
        return of(item.getCard(), Finish.fromCode(item.getFinishType()));
    }

    public static String code(Card card, Finish finish) {
        return of(card, finish).code();
    }

    /** The finish a price list or inventory row carries for the card's foil price. */
    public static Finish foilFinish(Card card) {
        return card.hasSurgeFoil() ? Finish.SURGE : Finish.FOIL;
    }

    /** Export codes never contain a star; WAR Japanese art and 40K surge keep their own letters. */
    private static String plain(String setCode, String number, Finish finish) {
        String code = SetList.fromScryfallCode(setCode);
        if ("40K".equals(code) && number.matches("\\d+★") && (finish == Finish.FOIL || finish == Finish.SURGE))
            return code + " " + number.substring(0, number.length() - 1) + "S";
        if ("PLST".equals(code)) {
            int separator = number.indexOf('-');
            if (separator > 0) return plain(number.substring(0, separator), number.substring(separator + 1), finish);
        }
        return code + " " + CollectorNumberCodes.forEntry(setCode, number).replace("*", "") + finish.code();
    }

    /** Intentional promo/base and List/original aliases may share stock; unrelated collisions still fail. */
    public static boolean canShare(TradeItem first, TradeItem second) {
        var a = first.getCard();
        var b = second.getCard();
        var firstCode = of(first);
        var secondCode = of(second);
        if (!firstCode.code().equals(secondCode.code())) return false;
        if (a.identity().equals(b.identity())) return true;
        // PLST C17-149 intentionally maps to C17 149. Only a List/original pair
        // with the same finish may use this alias, not two unrelated List identities.
        boolean listAlias = ("PLST".equalsIgnoreCase(a.getSetCode()) != "PLST".equalsIgnoreCase(b.getSetCode()))
                && first.getFinishType().equals(second.getFinishType());
        // A star printing and its plain number share a code once the star is dropped.
        boolean starAlias = a.getSetCode().equalsIgnoreCase(b.getSetCode())
                && a.getCollectorNumber().contains("★") != b.getCollectorNumber().contains("★")
                && a.getCollectorNumber().replace("★", "").equals(b.getCollectorNumber().replace("★", ""));
        return (firstCode.promoAlias() || secondCode.promoAlias() || listAlias || starAlias)
                && Objects.equals(a.getName(), b.getName())
                && Objects.equals(a.getLanguage(), b.getLanguage());
    }
}
