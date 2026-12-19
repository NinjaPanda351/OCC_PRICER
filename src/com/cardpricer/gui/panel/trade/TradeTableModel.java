package com.cardpricer.gui.panel.trade;

import com.cardpricer.model.*;
import com.cardpricer.service.BuyRateService;
import com.cardpricer.service.PricingService;
import javax.swing.table.DefaultTableModel;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/** One typed row owns quantity, condition, valuation and payout. List APIs are read views. */
public final class TradeTableModel extends DefaultTableModel {
    private static final String[] COLUMNS = {"", "Code", "Card Name", "Condition", "Qty", "Unit Price", "Total", "Rate", "Finish"};
    private final List<Row> rows = new ArrayList<>();
    private final PricingService pricing = new PricingService();
    private final com.cardpricer.service.ConditionPricing conditionPricing = com.cardpricer.service.ConditionPricing.standard(pricing);
    private final Set<Row> dirty = new LinkedHashSet<>();
    private BigDecimal market=BigDecimal.ZERO, credit=BigDecimal.ZERO, check=BigDecimal.ZERO;
    private long quantity; // saved trades from before the per-line limit can exceed an int
    public record Summary(BigDecimal market, BigDecimal credit, BigDecimal check, long quantity) {}
    private static final class Row {
        final TradeItem item;
        Condition condition;
        BigDecimal value;
        boolean selected;
        String rate = "";
        BuyRateService.PayoutResult payout;
        BigDecimal marketTotal=BigDecimal.ZERO, creditTotal=BigDecimal.ZERO, checkTotal=BigDecimal.ZERO;
        int countedQuantity;
        TradeLineCapture capture;
        com.cardpricer.service.ConditionPricing.Quote quote;
        Row(TradeItem item, Condition condition, BigDecimal value) { this.item=item; this.condition=condition; this.value=value; }
    }
    public void addTrade(TradeItem item, String condition, BigDecimal value) {
        Row row = new Row(item, Condition.valueOf(condition), money(value));
        com.cardpricer.service.TcgConditionPrices.shared().prefetch(item.getCard()); // so a later condition change finds TCGplayer's prices ready
        rows.add(row); dirty.add(row); fireTableRowsInserted(rows.size()-1, rows.size()-1);
    }
    private String workingCondition = "NM";
    /** Condition applied to new single-card adds; session-only, changed whenever a row's condition is edited. */
    public String getWorkingCondition() { return workingCondition; }
    public void setWorkingCondition(String condition) { workingCondition = Condition.valueOf(condition).name(); }
    /** Adds a new single card at the working condition, priced through the normal condition re-pricing path. */
    public void addTradeAtWorkingCondition(TradeItem item, BigDecimal nmValue) {
        addTradeAtCondition(item, nmValue, workingCondition);
    }
    /** As above, at the condition that was in force when the card was entered. */
    public void addTradeAtCondition(TradeItem item, BigDecimal nmValue, String condition) {
        addTrade(item, "NM", nmValue);
        if (!"NM".equals(condition)) {
            int index = rows.size() - 1;
            Row row = rows.get(index);
            row.condition = Condition.valueOf(condition);
            recomputeValue(row);
            fireTableRowsUpdated(index, index);
        }
    }
    /** Sets the condition of the given model rows (also becomes the working condition). */
    public void setConditions(int[] modelRows, String condition) {
        for (int index : modelRows) if (index >= 0 && index < rows.size()) setValueAt(condition, index, 3);
    }
    public void invalidatePayouts() { dirty.addAll(rows); }
    public Summary summary(java.util.function.BiFunction<TradeItem,BigDecimal,BuyRateService.PayoutResult> rates) {
        for(var row:dirty) {
            subtract(row);
            row.payout=rates.apply(row.item,row.value);
            row.countedQuantity=row.item.getQuantity();
            var count=BigDecimal.valueOf(row.countedQuantity);
            row.marketTotal=row.value.multiply(count);
            row.creditTotal=row.payout.creditPayout().multiply(count);
            row.checkTotal=row.payout.checkPayout().multiply(count);
            market=market.add(row.marketTotal); credit=credit.add(row.creditTotal); check=check.add(row.checkTotal);
            quantity+=row.countedQuantity;
            row.rate=percent(row.payout.appliedCreditRate())+" / "+percent(row.payout.appliedCheckRate())
                    +(row.payout.isBounty() ? " ★" : row.item.hasRateOverride() ? " ✎" : "");
            row.capture=null;
        }
        dirty.clear();
        return new Summary(market,credit.setScale(2,RoundingMode.HALF_UP),check.setScale(2,RoundingMode.HALF_UP),quantity);
    }
    /** Captures references to unchanged immutable rows; only edited rows need copying. */
    public List<TradeLineCapture> captureLines(Map<UUID,TradeLine> saved) {
        var result=new ArrayList<TradeLineCapture>(rows.size());
        for(var row:rows) {
            if(row.capture==null) row.capture=new TradeLineCapture(row.item,row.condition,row.value,row.payout,saved.get(row.item.getLineId()),priceBasis(row,saved.get(row.item.getLineId())));
            result.add(row.capture);
        }
        return List.copyOf(result);
    }
    /** How the row's worn-condition price was found; a price kept from a saved trade keeps its saved basis, a typed price has none. */
    private static String priceBasis(Row row,TradeLine saved) {
        if(row.condition==Condition.NM || row.item.getManualPrice()!=null) return "";
        var quote=row.quote;
        if(quote==null) return saved!=null && saved.condition()==row.condition ? saved.priceBasis() : "";
        return switch(quote.basis()) {
            case NEAR_MINT -> "";
            case TCGPLAYER -> "TCGplayer "+row.condition.name();
            case PERCENTAGE -> "Percentage";
            case FALLBACK -> {
                String reason=quote.note()==null ? "" : quote.note().replaceFirst("^Used the condition percentage:\\s*","").replaceFirst("\\.$","").strip();
                yield reason.isEmpty() ? "Percentage (fallback)" : "Percentage (fallback: "+reason+")";
            }
        };
    }
    private static String percent(BigDecimal rate) {
        var value=rate.movePointRight(2).setScale(1,RoundingMode.HALF_UP).stripTrailingZeros();
        return value.toPlainString()+"%";
    }
    /**
     * Parses a typed rate. {@code "80"} means 80% for credit and check, {@code "80/60"} means 80% credit and 60% check,
     * and blank or {@code "auto"} returns to the buy-rate rules.
     *
     * @return {@code {credit, check}} as fractions, an empty array to reset, or {@code null} if the text is not valid
     */
    public static BigDecimal[] parseRates(String text) {
        String cleaned=text==null ? "" : text.replace("%","").replace("✎","").replace("★","").trim().toLowerCase(Locale.ROOT);
        if(cleaned.isEmpty() || cleaned.equals("auto")) return new BigDecimal[0];
        String[] parts=cleaned.split("\\s*[/,]\\s*");
        if(parts.length>2) return null;
        try {
            var rates=new BigDecimal[2];
            for(int i=0;i<2;i++) {
                var percent=new BigDecimal(parts[Math.min(i,parts.length-1)].trim());
                if(percent.signum()<=0 || percent.compareTo(BigDecimal.valueOf(100))>0) return null;
                rates[i]=percent.movePointLeft(2).setScale(4,RoundingMode.HALF_UP);
            }
            return rates;
        } catch(NumberFormatException invalid) { return null; }
    }
    /** The rate in the form the editor accepts, such as {@code 75/50}. */
    public String editableRate(int index) {
        var payout=rows.get(index).payout;
        if(payout==null) return "";
        return percent(payout.appliedCreditRate()).replace("%","")+"/"+percent(payout.appliedCheckRate()).replace("%","");
    }
    public String finishAt(int index) { return rows.get(index).item.getFinishType(); }
    /** How this row's condition price was found, or {@code null} for a price kept from a saved trade or typed by hand. */
    public com.cardpricer.service.ConditionPricing.Quote quoteAt(int index) { return rows.get(index).quote; }
    /** Prices every row again, for when TCGplayer's prices arrive or the setting changes; hand-typed prices stay. */
    public void requote() {
        for(int i=0;i<rows.size();i++) {
            var row=rows.get(i);
            if(row.condition==Condition.NM || row.item.getManualPrice()!=null) continue;
            recomputeValue(row);dirty.add(row);fireTableRowsUpdated(i,i);
        }
    }
    /** Re-prices only the rows that fell back to percentages, once TCGplayer's prices have arrived. Returns whether any changed. */
    public boolean requoteFlagged() {
        boolean changed=false;
        for(int i=0;i<rows.size();i++) {
            var row=rows.get(i);
            if(row.quote==null || !row.quote.flagged() || row.item.getManualPrice()!=null) continue;
            var before=row.value;
            recomputeValue(row);
            if(row.quote.flagged() && before.equals(row.value)) continue;
            dirty.add(row);fireTableRowsUpdated(i,i);changed=true;
        }
        return changed;
    }
    private void recomputeValue(Row row) {
        var quote=conditionPricing.quote(row.item.getCard(),row.item.getFinishType(),row.condition.name(),row.item.getUnitPrice());
        row.quote=quote;
        row.value=money(quote.value());
        if (row.condition.name().equals(row.item.getManualCondition())) row.value=row.item.getManualPrice();
    }
    private void subtract(Row row) {
        market=market.subtract(row.marketTotal); credit=credit.subtract(row.creditTotal); check=check.subtract(row.checkTotal);
        quantity-=row.countedQuantity;
    }
    public BigDecimal priceAt(int row) { return rows.get(row).value; }
    public BigDecimal totalAt(int row) { return priceAt(row).multiply(BigDecimal.valueOf(rows.get(row).item.getQuantity())); }
    public UUID idAt(int row) { return rows.get(row).item.getLineId(); }
    public int indexOf(UUID id) {
        for (int i=0;i<rows.size();i++) if (idAt(i).equals(id)) return i;
        return -1;
    }
    public List<TradeItem> items() { return new AbstractList<>() {
        public TradeItem get(int i) { return rows.get(i).item; } public int size() { return rows.size(); }
    }; }
    public List<String> conditions() { return new AbstractList<>() {
        public String get(int i) { return rows.get(i).condition.name(); } public int size() { return rows.size(); }
        public String set(int i, String condition) { String old=get(i); rows.get(i).condition=Condition.valueOf(condition); dirty.add(rows.get(i)); return old; }
    }; }
    public List<BuyRateService.PayoutResult> payouts() { return new AbstractList<>() {
        public BuyRateService.PayoutResult get(int i) { return rows.get(i).payout; } public int size() { return rows.size(); }
        public BuyRateService.PayoutResult set(int i, BuyRateService.PayoutResult value) {
            var old=get(i); rows.get(i).payout=value; return old;
        }
    }; }
    @Override public int getRowCount() { return rows == null ? 0 : rows.size(); }
    @Override public int getColumnCount() { return COLUMNS.length; }
    @Override public String getColumnName(int column) { return COLUMNS[column]; }
    @Override public Class<?> getColumnClass(int column) {
        return switch(column) { case 0 -> Boolean.class; case 4 -> Integer.class; default -> String.class; };
    }
    @Override public boolean isCellEditable(int row, int column) { return column==0 || column==3 || column==4 || column==5 || column==8; } // Rate opens a dialog instead of editing in place
    @Override public Object getValueAt(int index, int column) {
        Row row=rows.get(index);
        return switch(column) {
            case 0 -> row.selected;
            case 1 -> row.item.getSetCollectorCode();
            case 2 -> row.item.getCard().getName() + (row.item.isFoil() ? " ("+row.item.getFinish()+")" : "");
            case 3 -> row.condition.name();
            case 4 -> row.item.getQuantity();
            case 5 -> "$"+row.value.toPlainString();
            case 6 -> "$"+totalAt(index).toPlainString();
            case 7 -> row.rate;
            case 8 -> row.item.getFinish();
            default -> throw new IndexOutOfBoundsException(column);
        };
    }
    @Override public void setValueAt(Object value, int index, int column) {
        Row row=rows.get(index);
        switch(column) {
            case 0 -> row.selected=Boolean.TRUE.equals(value);
            case 3 -> {
                row.condition=Condition.valueOf(value.toString());
                workingCondition=row.condition.name();
                recomputeValue(row);
            }
            case 4 -> {
                int entered=Integer.parseInt(value.toString());
                if(entered>TradeItem.MAX_QUANTITY && entered!=row.item.getQuantity())
                    throw new IllegalArgumentException("Quantity can be at most "+TradeItem.MAX_QUANTITY+" per line");
                row.item.setQuantity(entered);
            }
            case 5 -> {
                row.value=money(new BigDecimal(value.toString().replace("$", "").trim()));
                row.item.setManualOverride(row.condition.name(),row.value);
            }
            case 6 -> { return; } // Derived total has no independent state.
            case 7 -> {
                var rates=parseRates(Objects.toString(value,""));
                if(rates==null) throw new IllegalArgumentException("Enter a rate such as 80 or 80/60");
                if(rates.length==0) row.item.resetRate(); else row.item.setRateOverride(rates[0],rates[1]);
            }
            case 8 -> {
                String code=switch(Objects.toString(value,"").trim().toLowerCase(Locale.ROOT)) {
                    case "foil","f" -> "F"; case "etched","e" -> "E"; case "surge foil","surge","s" -> "S"; default -> "";
                };
                if(code.equals(row.item.getFinishType())) return;
                row.item.setFinish(code);
                recomputeValue(row);
            }
            default -> throw new IllegalArgumentException("Read-only column");
        }
        if(column==3 || column==4 || column==5 || column==7 || column==8) dirty.add(row);
        fireTableCellUpdated(index,column);
        if (column==3 || column==4 || column==5 || column==7 || column==8) {
            fireTableCellUpdated(index,6);
        }
        if (column==8) { fireTableCellUpdated(index,1);fireTableCellUpdated(index,2);fireTableCellUpdated(index,5); }
    }
    @Override public void removeRow(int index) { var row=rows.remove(index); dirty.remove(row); subtract(row); fireTableRowsDeleted(index,index); }
    @Override public void setRowCount(int count) {
        if (rows==null) return;
        if (count!=0) throw new IllegalArgumentException("Use addTrade");
        rows.clear(); dirty.clear(); market=credit=check=BigDecimal.ZERO; quantity=0; fireTableDataChanged();
    }
    private static BigDecimal money(BigDecimal value) {
        if (value.signum()<0) throw new IllegalArgumentException("Price must be non-negative");
        return value.setScale(2,RoundingMode.UNNECESSARY);
    }
}
