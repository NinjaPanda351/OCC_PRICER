package com.cardpricer.service;

import com.cardpricer.model.Card;
import com.cardpricer.model.CardEntry;
import com.cardpricer.model.Finish;
import com.cardpricer.model.TradeItem;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PosProfileTest {
    @TempDir Path directory;
    private PosProfile previous;

    private static final PosProfile OTHER = new PosProfile("Other store", 1, "12", "9.1", "EXEMPT", "", false, "X", "Y", "Z");

    @BeforeEach void remember() { previous = PosProfiles.active(); }
    @AfterEach void restore() { PosProfiles.activate(previous); }

    private static Card card(String name, String set, String number) {
        Card card = new Card(name, set, number);
        card.setPrice("12.00"); card.setFoilPrice("14.00"); card.setEtchedPrice("16.00"); card.setRarity("rare");
        return card;
    }

    @Test
    void occProfileIsTheDefaultAndMatchesTheLongStandingSettings() {
        assertEquals(new PosProfile("OCC", 1, "05", "5.2", "TAX", "ɕ", true, "F", "E", "S"), PosProfile.OCC);
        assertSame(PosProfile.OCC, assertDoesNotThrow(() -> PosProfiles.load(directory.resolve("missing.json"))));
    }

    @Test
    void otherLettersAndAliasingChangeEveryStockCode() {
        Card normal = card("Name", "mkm", "1"), promo = card("Promo", "pm15", "12s"), surge = card("Surge", "40k", "129★");
        assertEquals("MKM 1X", StockCodePolicy.code(normal, Finish.FOIL, OTHER));
        assertEquals("MKM 1Y", StockCodePolicy.code(normal, Finish.ETCHED, OTHER));
        assertEquals("MKM 1Z", StockCodePolicy.code(normal, Finish.SURGE, OTHER));
        assertEquals("40K 129Z", StockCodePolicy.code(surge, Finish.SURGE, OTHER));
        // aliasing off: the promo set keeps its own identifier
        assertEquals("PM15 12sX", StockCodePolicy.code(promo, Finish.FOIL, OTHER));
        assertEquals("M15 12F", StockCodePolicy.code(promo, Finish.FOIL, PosProfile.OCC));
        // aliasing on, with this profile's foil letter
        var aliased = new PosProfile("A", 1, "05", "5.2", "TAX", "", true, "X", "E", "S");
        assertEquals("M15 12X", StockCodePolicy.code(promo, Finish.NORMAL, aliased));
    }

    @Test
    void priceListRowsUseTheActiveProfile() {
        Card card = card("Name", "mkm", "1");
        PosProfiles.activate(OTHER);
        var entry = new CardEntry(card, Finish.FOIL);
        assertEquals("MKM 1X", entry.getSetCollectorCode());
        assertTrue(CardCsvEncoder.row(entry, CsvExportService.ExportFormat.IMPORT_UTILITY).startsWith("12,9.1,MKM 1X,"));
        assertTrue(CardCsvEncoder.row(entry, CsvExportService.ExportFormat.IMPORT_UTILITY).contains(",EXEMPT,"));
        PosProfiles.activate(PosProfile.OCC);
        assertTrue(CardCsvEncoder.row(new CardEntry(card, Finish.FOIL), CsvExportService.ExportFormat.IMPORT_UTILITY)
                .startsWith("05,5.2,MKM 1F,"));
    }

    @Test
    void receivingFileUsesTheProfileForFilingTaxCommasAndCodes() throws Exception {
        PosProfiles.activate(OTHER);
        var service = new TradeReceivingExportService(directory, ignored -> {});
        String filename = service.exportToPOSFormat(List.of(new TradeItem(card("Koma, Test", "tst", "12"), true, 1, "F")),
                "Trader", "Customer", List.of(new BigDecimal("10.00")), List.of(1), "credit");
        String[] fields = Files.readString(Path.of(filename)).split("\\r\\n")[1].split(",", -1);
        assertEquals("12", fields[1]);
        assertEquals("9.1", fields[2]);
        assertEquals("TST 12X", fields[4]);
        assertEquals("Koma Test (Foil)", fields[7]);   // commas are removed when the replacement is empty
        assertEquals("EXEMPT", fields[17]);
    }

    @Test
    void invalidSettingsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new PosProfile("", 1, "05", "5.2", "TAX", "", true, "F", "E", "S"));
        assertThrows(IllegalArgumentException.class, () -> new PosProfile("A", 0, "05", "5.2", "TAX", "", true, "F", "E", "S"));
        assertThrows(IllegalArgumentException.class, () -> new PosProfile("A", 1, "", "5.2", "TAX", "", true, "F", "E", "S"));
        assertThrows(IllegalArgumentException.class, () -> new PosProfile("A", 1, "0,5", "5.2", "TAX", "", true, "F", "E", "S"));
        assertThrows(IllegalArgumentException.class, () -> new PosProfile("A", 1, "05", "5.2", "TAX", ",", true, "F", "E", "S"));
        assertThrows(IllegalArgumentException.class, () -> new PosProfile("A", 1, "05", "5.2", "TAX", "ab", true, "F", "E", "S"));
        assertThrows(IllegalArgumentException.class, () -> new PosProfile("A", 1, "05", "5.2", "TAX", "", true, "F", "F", "S"));
        assertThrows(IllegalArgumentException.class, () -> new PosProfile("A", 1, "05", "5.2", "TAX", "", true, "f", "E", "S"));
        assertThrows(IllegalArgumentException.class, () -> new PosProfile("A", 1, "05", "5.2", "TAX", "", true, "F", "E", ""));
    }

    @Test
    void jsonRoundTripsAndOlderFilesKeepOccValuesForMissingSettings() {
        assertEquals(OTHER, PosProfile.fromJson(OTHER.toJson()));
        var partial = PosProfile.fromJson(new JSONObject().put("name", "Partial").put("department", "07"));
        assertEquals("07", partial.department());
        assertEquals(PosProfile.OCC.category(), partial.category());
        assertEquals(PosProfile.OCC.surgeLetter(), partial.surgeLetter());
    }

    @Test
    void savesAreVersionedKeepHistoryAndRejectStaleEditors() throws IOException {
        Path file = directory.resolve("config/pos-profile.json");
        PosProfile second = PosProfiles.save(file, OTHER, 1);
        assertEquals(2, second.version());
        assertEquals(second, PosProfiles.load(file));
        PosProfile third = PosProfiles.save(file, PosProfile.OCC, 2);
        assertEquals(3, third.version());
        assertEquals(List.of(1, 2), PosProfiles.history(file).stream().map(PosProfile::version).toList());
        assertEquals(OTHER.withVersion(2), PosProfiles.history(file).get(1));
        var stale = assertThrows(IOException.class, () -> PosProfiles.save(file, OTHER, 1));
        assertTrue(stale.getMessage().contains("version 3"));
        assertEquals(third, PosProfiles.load(file));
    }

    @Test
    void anInvalidSavedFileIsReportedNotSilentlyReplaced() throws IOException {
        Path file = directory.resolve("pos-profile.json");
        Files.writeString(file, "{\"department\":\"\"}");
        assertThrows(IOException.class, () -> PosProfiles.load(file));
        assertThrows(IOException.class, () -> PosProfiles.save(file, OTHER, 1));
        assertEquals("{\"department\":\"\"}", Files.readString(file));
    }
}
