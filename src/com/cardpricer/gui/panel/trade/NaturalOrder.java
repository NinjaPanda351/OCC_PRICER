package com.cardpricer.gui.panel.trade;

import java.util.Comparator;

/** Text order in which runs of digits compare as numbers. */
public final class NaturalOrder {
    private NaturalOrder() {}

    /**
     * Natural-sort comparator for the Code column: treats embedded digit runs as numbers
     * so "TDM 2" sorts before "TDM 11" instead of after.
     */
    public static final Comparator<String> COMPARATOR = (a, b) -> {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            char ca = a.charAt(i), cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int ni = i, nj = j;
                while (ni < a.length() && Character.isDigit(a.charAt(ni))) ni++;
                while (nj < b.length() && Character.isDigit(b.charAt(nj))) nj++;
                int diff = Integer.compare(
                        Integer.parseInt(a.substring(i, ni)),
                        Integer.parseInt(b.substring(j, nj)));
                if (diff != 0) return diff;
                i = ni; j = nj;
            } else {
                if (ca != cb) return Character.compare(ca, cb);
                i++; j++;
            }
        }
        return (a.length() - i) - (b.length() - j);
    };
}
