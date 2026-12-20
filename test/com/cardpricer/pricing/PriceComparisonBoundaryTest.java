package com.cardpricer.pricing;

import com.cardpricer.model.Card;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class PriceComparisonBoundaryTest {
    private static final Card CARD = new Card("Synthetic", "TST", "1");

    private static List<PriceComparison.Entry> build(String condition, BigDecimal market,
                                                     TcgConditionPrices.Lookup tcg, Optional<BigDecimal> kingdom) {
        return PriceComparison.build(CARD, "", condition, market, (c, f) -> tcg, (c, f) -> kingdom);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "0.00", "-1"})
    void anAbsentOrNonPositiveMarketPriceShowsADashAndSaysWhy(String market) {
        var row = build("NM", market == null ? null : new BigDecimal(market), null, Optional.empty()).get(0);
        assertEquals("—", row.text());
        assertEquals("No market price for this finish", row.tooltip());
    }

    @ParameterizedTest
    @CsvSource({"0.1, $0.10", "2, $2.00", "2.004, $2.00", "2.005, $2.01", "1234.5, $1234.50"})
    void moneyIsShownToTheCent(String market, String text) {
        assertEquals(text, build("NM", new BigDecimal(market), null, Optional.empty()).get(0).text());
    }

    @Test void noTcgplayerLookupAtAllIsReportedAsUnavailable() {
        var rows = build("LP", BigDecimal.ONE, null, Optional.empty());
        assertEquals("TCGplayer prices are unavailable", rows.get(1).tooltip());
        assertEquals("TCGplayer prices are unavailable", rows.get(2).tooltip());
    }

    @Test void aSkuWithoutALowPriceShowsADashForThatRowOnly() {
        var sku = new TcgConditionPrices.Sku("LP", "Normal", new BigDecimal("2"), null, null, 5);
        var rows = build("LP", BigDecimal.ONE, new TcgConditionPrices.Lookup(sku, null), Optional.of(BigDecimal.ZERO));
        assertEquals("$2.00", rows.get(1).text());
        assertEquals("—", rows.get(2).text());
        assertEquals("—", rows.get(3).text(), "a zero Card Kingdom price is not shown");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    void aMissingConditionIsLabelledNearMint(String condition) {
        assertEquals("TCGplayer NM market", build(condition, BigDecimal.ONE, null, Optional.empty()).get(1).label());
    }

    @Test void theRealSourcesAreReadForTheRequestedConditionAndFinish() {
        var card = new Card("Synthetic", "TST", "1");
        card.setProviderId("abc");
        card.setTcgplayerIds("1", "");
        var tcg = new TcgConditionPrices(Path.of("unused"), url -> { throw new AssertionError("No network: " + url); });
        tcg.useSetIds(Map.of("TST", 1));
        tcg.use(1, Map.of(1L, List.of(new TcgConditionPrices.Sku("MP", "Foil", new BigDecimal("3"), new BigDecimal("2"), null, 5))));
        var kingdom = new CardKingdomPrices(Path.of("unused"));
        kingdom.use(new CardKingdomPrices.PriceList("2026-01-01", Map.of("abc|F", "5.00")));

        var rows = PriceComparison.build(card, "F", "mp", new BigDecimal("4"), tcg, kingdom);

        assertEquals(List.of("$4.00", "$3.00", "$2.00", "$5.00"), rows.stream().map(PriceComparison.Entry::text).toList());
        assertEquals("TCGplayer MP low", rows.get(2).label());
    }
}
