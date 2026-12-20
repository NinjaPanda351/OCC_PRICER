package com.cardpricer.pos;

import com.cardpricer.pricing.SettlementEngine;
import com.cardpricer.model.TradeItem;
import java.io.IOException;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Writes a receiving file through the live encoder, settled at fixed 50% credit and 40% check. */
record PosExport(Path directory) {
    String exportToPOSFormat(List<TradeItem> items, String trader, String customer,
                             List<BigDecimal> prices, List<Integer> quantities, String paymentType) throws IOException {
        var lines = new ArrayList<SettlementEngine.Line>();
        for (int i = 0; i < items.size(); i++) {
            var quantity = BigDecimal.valueOf(quantities.get(i));
            var price = prices.get(i);
            lines.add(new SettlementEngine.Line(Integer.toString(i), quantities.get(i), price.multiply(quantity),
                    price.multiply(new BigDecimal("0.50")).setScale(2, RoundingMode.HALF_UP).multiply(quantity),
                    price.multiply(new BigDecimal("0.40")).setScale(2, RoundingMode.HALF_UP).multiply(quantity),
                    !"MISC".equalsIgnoreCase(items.get(i).getCard().getSetCode())));
        }
        var content = new StringWriter();
        TradePosEncoder.write(content, items, prices,
                new SettlementEngine().settle(lines, paymentType, BigDecimal.ZERO, BigDecimal.ZERO));
        Path file = directory.resolve("trade_" + java.util.UUID.randomUUID() + ".csv");
        Files.writeString(file, content.toString(), StandardCharsets.UTF_8);
        return file.toString();
    }
}
