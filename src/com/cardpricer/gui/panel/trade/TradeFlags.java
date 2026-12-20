package com.cardpricer.gui.panel.trade;

import com.cardpricer.model.TradeItem;
import com.cardpricer.pricing.ConditionPricing;
import com.cardpricer.pricing.PriceEvidence;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Finds trade rows whose price deserves a second look, and says why. No Swing state. */
public final class TradeFlags {
    private TradeFlags() {}

    public record Flag(int row, String cardName, String reason) {}

    /** Reason a credit offer is too generous, or null. */
    public static String buyRateReason(BigDecimal creditPerCard, Optional<BigDecimal> retail) {
        if (creditPerCard == null || retail == null || retail.isEmpty()) return null;
        if (creditPerCard.compareTo(retail.get()) <= 0) return null;
        return "Credit offer $" + creditPerCard.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
                + " is above Card Kingdom retail $" + retail.get().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    /** Joins the applicable reasons for one row; empty string when nothing is wrong. */
    public static String reasons(PriceEvidence evidence, ConditionPricing.Quote quote, String buyRate) {
        var parts = new ArrayList<String>();
        if (evidence != null && evidence.warns()) parts.add("Weak price (" + evidence.source() + "): " + String.join(" ", evidence.notes()));
        if (quote != null && quote.flagged()) parts.add("Condition price: " + quote.note());
        if (buyRate != null) parts.add(buyRate);
        return String.join("; ", parts);
    }

    /** Reason for one model row (empty when fine). Uses the row's current payout, so refresh totals first. */
    public static String reasonFor(TradeTableModel model, int row, java.util.function.BiFunction<com.cardpricer.model.Card, String, Optional<BigDecimal>> retail) {
        TradeItem item = model.items().get(row);
        String condition = model.conditions().get(row);
        boolean manual = item.getManualPrice() != null && condition.equals(item.getManualCondition());
        var evidence = PriceEvidence.of(item.getCard(), item.getFinishType(), manual);
        var payout = model.payouts().get(row);
        String buy = payout == null ? null : buyRateReason(payout.creditPayout(), retail.apply(item.getCard(), item.getFinishType()));
        return reasons(evidence, model.quoteAt(row), buy);
    }

    public static List<Flag> scan(TradeTableModel model, java.util.function.BiFunction<com.cardpricer.model.Card, String, Optional<BigDecimal>> retail) {
        var result = new ArrayList<Flag>();
        for (int i = 0; i < model.getRowCount(); i++) {
            String reason = reasonFor(model, i, retail);
            if (!reason.isEmpty()) result.add(new Flag(i, model.items().get(i).getCard().getName(), reason));
        }
        return result;
    }

    /** Next flagged row after {@code current} (cycling), or -1 when none. */
    public static int next(List<Flag> flags, int current) {
        if (flags.isEmpty()) return -1;
        for (var f : flags) if (f.row() > current) return f.row();
        return flags.get(0).row();
    }

    public static String summary(int count) {
        return count == 0 ? "" : "⚠ " + count + (count == 1 ? " card needs a look" : " cards need a look");
    }
}
