package com.cardpricer.gui.panel.trade;

import com.cardpricer.model.*;
import com.cardpricer.pricing.BuyRateService;
import com.cardpricer.catalog.ProviderCardMapper;
import java.math.BigDecimal;
import java.util.UUID;

/** Detached editor state. Provider encoding and validation can run on the save worker. */
public final class TradeLineCapture {
    private final UUID id;
    private final Card card;
    private final String savedJson;
    private final Finish finish;
    private final Condition condition;
    private final int quantity;
    private final BigDecimal base, value, creditRate, checkRate, overrideValue;
    private final String overrideCondition, priceBasis;
    private volatile TradeLine encoded;

    TradeLineCapture(TradeItem item, Condition condition, BigDecimal value,
                     BuyRateService.PayoutResult payout, TradeLine saved, String priceBasis) {
        id=item.getLineId(); card=item.getCard().copy(); savedJson=saved==null ? null : saved.cardJson();
        finish=Finish.fromCode(item.getFinishType()); this.condition=condition; quantity=item.getQuantity();
        base=item.getUnitPrice(); this.value=value;
        creditRate=payout.appliedCreditRate(); checkRate=payout.appliedCheckRate();
        overrideCondition=item.getManualCondition(); overrideValue=item.getManualPrice();
        this.priceBasis=priceBasis==null ? "" : priceBasis;
    }

    public TradeLine encode() {
        var result=encoded;
        if(result==null) {
            result=new TradeLine(id,card.identity(),savedJson==null ? ProviderCardMapper.toJson(card).toString() : savedJson,
                    finish,condition,quantity,base,value,creditRate,checkRate,overrideCondition,overrideValue,priceBasis);
            encoded=result;
        }
        return result;
    }
}
