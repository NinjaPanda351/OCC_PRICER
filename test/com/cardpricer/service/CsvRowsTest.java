package com.cardpricer.service;

import org.apache.commons.csv.CSVFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class CsvRowsTest {

    @Test
    void rowQuotesOnlyWhatNeedsIt() {
        assertEquals("plain,\"a,b\",\"say \"\"hi\"\"\",12,,x", CsvRows.row("plain", "a,b", "say \"hi\"", 12, null, "x"));
    }

    @Test
    void awkwardFieldsSurviveARoundTrip() throws IOException {
        String[] fields = {"a\r\nb", " padded ", "", "ɕ日本", "#"};
        try (var parser = CSVFormat.RFC4180.parse(new StringReader(CsvRows.row((Object[]) fields)))) {
            var records = parser.getRecords();
            assertEquals(1, records.size());
            assertArrayEquals(fields, records.getFirst().values());
        }
    }

    @Test
    void everyWrittenRowEndsWithCrLf() throws IOException {
        var writer = new StringWriter();
        CsvRows.write(writer, "a", "b,c");
        CsvRows.writeRow(writer, "already,encoded");
        assertEquals("a,\"b,c\"\r\nalready,encoded\r\n", writer.toString());
    }

    @ParameterizedTest
    @CsvSource({"0,0.00", "1.005,1.01", "1.004,1.00", "-1.005,-1.01", "1E+3,1000.00", "1234567.8,1234567.80"})
    void moneyHasTwoDecimalsRoundedHalfUp(String input, String expected) {
        assertEquals(expected, CsvRows.money(new BigDecimal(input)));
    }

    @Test
    void moneyIgnoresTheDefaultLocale() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            assertEquals("1234.50", CsvRows.money(new BigDecimal("1234.5")));
        } finally {
            Locale.setDefault(previous);
        }
    }
}
