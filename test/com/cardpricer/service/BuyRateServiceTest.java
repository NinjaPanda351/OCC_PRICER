package com.cardpricer.service;

import static org.junit.jupiter.api.Assertions.*;

import com.cardpricer.model.BountyCard;
import com.cardpricer.model.BuyRateRule;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class BuyRateServiceTest {
    private static final String HEADER = "CARD NAME,CREDIT PERCENT,CHECK PERCENT\n";

    @TempDir
    Path temp;

    private BuyRateService service() {
        return new BuyRateService(temp.resolve("rates.json"));
    }

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }

    private static BuyRateRule rule(String threshold, String credit, String check) {
        return new BuyRateRule(money(threshold), money(credit), money(check));
    }

    private static BountyCard bounty(String name, String credit, String check) {
        return new BountyCard(name, money(credit), money(check));
    }

    private static List<BuyRateRule> tiers() {
        return List.of(rule("20", "0.70", "0.60"), rule("0", "0.30", "0.20"), rule("5", "0.50", "0.40"));
    }

    private Path csv(String content) throws IOException {
        return Files.writeString(temp.resolve("bounties.csv"), content);
    }

    @ParameterizedTest
    @CsvSource({
        "0, 0.30, 0.00, 0.00",
        "4.99, 0.30, 1.50, 1.00",
        "5, 0.30, 1.50, 1.00",
        "5.00, 0.30, 1.50, 1.00",
        "5.01, 0.50, 2.51, 2.00",
        "20, 0.50, 10.00, 8.00",
        "20.01, 0.70, 14.01, 12.01"
    })
    void aTierAppliesOnlyAboveItsThreshold(String market, String creditRate, String credit, String check) {
        var service = service();
        service.saveRules(tiers());

        var result = service.computePayout("TST", "1", "Card", money(market));

        assertEquals(money(creditRate), result.appliedCreditRate());
        assertEquals(money(credit), result.creditPayout());
        assertEquals(money(check), result.checkPayout());
        assertFalse(result.isBounty());
    }

    @Test
    void newInstallUsesDefaultRates() {
        var service = service();

        var result = service.computePayout("TST", "1", null, money("10.01"));

        assertEquals(money("5.01"), result.creditPayout());
        assertEquals(money("4.00"), result.checkPayout());
        assertEquals("defaults-50-40-v1", service.getRevision());
        assertEquals(1, service.getRules().size());
        assertTrue(service.getBounties().isEmpty());
        assertEquals("saved locally", service.getSyncStatus());
    }

    @Test
    void bountyOverridesTiersByNameIgnoringCaseAndPrinting() {
        var service = service();
        service.saveRules(tiers());
        service.saveBounties(List.of(bounty("Sol Ring", "0.90", "0.80")));

        var result = service.computePayout("ANY", "999", "sOL rING", money("100"));

        assertTrue(result.isBounty());
        assertEquals(money("90.00"), result.creditPayout());
        assertEquals(money("80.00"), result.checkPayout());
        assertEquals(money("0.90"), result.appliedCreditRate());
        assertEquals(money("0.80"), result.appliedCheckRate());
    }

    @Test
    void bountyRequiresTheWholeName() {
        var service = service();
        service.saveBounties(List.of(bounty("Sol Ring", "0.90", "0.80")));

        for (String name : new String[] {null, "", "Sol", "Sol Ring ", "Sol Rings"})
            assertFalse(service.computePayout("TST", "1", name, money("1")).isBounty(), String.valueOf(name));
    }

    @Test
    void savedRulesAndBountiesAreSortedAndSurviveReopening() {
        var service = service();
        service.saveRules(tiers());
        service.saveBounties(List.of(bounty("zed", "0.5", "0.4"), bounty("Alpha", "0.6", "0.5")));

        var reopened = service();

        assertEquals(
                List.of(money("0"), money("5"), money("20")),
                reopened.getRules().stream().map(r -> r.thresholdMin).toList());
        assertEquals(
                List.of("Alpha", "zed"),
                reopened.getBounties().stream().map(b -> b.cardName).toList());
        assertEquals(service.getRevision(), reopened.getRevision());
    }

    @Test
    void rulesWithoutACatchAllOrWithRepeatedThresholdsAreRejectedUnchanged() {
        var service = service();

        for (List<BuyRateRule> bad : List.of(
                List.<BuyRateRule>of(),
                List.of(rule("1", "0.5", "0.4")),
                List.of(rule("0", "0.5", "0.4"), rule("5", "0.6", "0.5"), rule("5.00", "0.7", "0.6"))))
            assertThrows(IllegalArgumentException.class, () -> service.saveRules(bad));

        assertFalse(Files.exists(temp.resolve("rates.json")));
        assertEquals("defaults-50-40-v1", service.getRevision());
    }

    @Test
    void eachSaveAdvancesTheGenerationAndRevision() {
        var service = service();
        int generation = BuyRateService.getSaveGeneration();
        service.saveRules(tiers());
        String revision = service.getRevision();
        assertTrue(BuyRateService.getSaveGeneration() > generation);

        generation = BuyRateService.getSaveGeneration();
        service.saveBounties(List.of());

        assertTrue(BuyRateService.getSaveGeneration() > generation);
        assertNotEquals(revision, service.getRevision());
    }

    @Test
    void publishedSaveReachesOtherViewsOnlyWhenTheyRefresh() {
        var reader = service();
        reader.refreshFromPublished();
        assertEquals("defaults-50-40-v1", reader.getRevision());
        var writer = service();
        writer.saveRules(tiers());
        writer.saveBounties(List.of(bounty("Sol Ring", "0.9", "0.8")));
        assertEquals("defaults-50-40-v1", reader.getRevision());

        reader.refreshFromPublished();
        reader.refreshFromPublished();

        assertEquals(writer.getRevision(), reader.getRevision());
        assertEquals(3, reader.getRules().size());
        assertTrue(reader.computePayout("TST", "1", "Sol Ring", money("1")).isBounty());
    }

    @Test
    void failedReloadKeepsTheLoadedRates() throws Exception {
        var service = service();
        service.saveRules(tiers());
        Files.writeString(temp.resolve("rates.json"), "{\"rules\":[]}");

        assertThrows(UncheckedIOException.class, service::reload);

        assertEquals(3, service.getRules().size());
    }

    @Test
    void unparsableLocalDocumentFailsLoudly() throws Exception {
        Files.writeString(temp.resolve("rates.json"), "{not json");

        assertThrows(JSONException.class, this::service);
    }

    @Test
    void pendingFlagInTheStoredDocumentIsReportedAsPendingSync() throws Exception {
        var service = service();
        service.saveRules(tiers());

        assertEquals("pending sync", service().getSyncStatus());

        JSONObject stored = new JSONObject(Files.readString(temp.resolve("rates.json")));
        Files.writeString(
                temp.resolve("rates.json"), stored.put("pending", false).toString());
        assertEquals("saved locally", service().getSyncStatus());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Card,80\n",
                "Card,80,60,extra\n",
                "Card,80,60,\n",
                ",80,60\n",
                "\"   \",80,60\n",
                "Card,,60\n",
                "Card,80,\n",
                "Card,eighty,60\n",
                "Card,80%,60\n",
                "Card,0,60\n",
                "Card,80,-1\n",
                "Card,80,100.01\n"
            })
    void malformedBountyRowFailsTheWholeImport(String row) throws Exception {
        Path file = csv(HEADER + "Good,80,60\n" + row);

        var error = assertThrows(
                IOException.class, () -> service().parseBountyCsv(file.toFile()));

        assertTrue(error.getMessage().contains("record 3"), error.getMessage());
    }

    @Test
    void importSkipsCommentsAndBlankLinesAndTrimsValues() throws Exception {
        Path file = csv("# my list\n\n" + HEADER + "\n# note\n  Sol Ring  , 100 , 0.5 \n");

        var parsed = service().parseBountyCsv(file.toFile());

        assertEquals(1, parsed.size());
        assertEquals("Sol Ring", parsed.getFirst().cardName);
        assertEquals(0, BigDecimal.ONE.compareTo(parsed.getFirst().creditRate));
        assertEquals(0, money("0.005").compareTo(parsed.getFirst().checkRate));
    }

    @Test
    void headerIsOptionalAndCaseInsensitive() throws Exception {
        var service = service();

        assertEquals(1, service.parseBountyCsv(csv("Card,80,60\n").toFile()).size());
        assertEquals(
                1,
                service.parseBountyCsv(csv("card name,c,k\nCard,80,60\n").toFile())
                        .size());
        assertTrue(service.parseBountyCsv(csv(HEADER).toFile()).isEmpty());
        assertTrue(service.parseBountyCsv(csv("").toFile()).isEmpty());
    }

    @Test
    void missingImportFileIsAnIoError() {
        assertThrows(
                IOException.class,
                () -> service().parseBountyCsv(temp.resolve("absent.csv").toFile()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CARD NAME,CREDIT PERCENT,CHECK PERCENT\nSol Ring,80,60\n", "Sol Ring,80,60\n"})
    void byteOrderMarkIsIgnored(String text) throws Exception {
        var parsed = service().parseBountyCsv(csv("\uFEFF" + text).toFile());

        assertEquals(1, parsed.size());
        assertEquals("Sol Ring", parsed.getFirst().cardName);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"Unterminated,80,60\n", "\"a\"b,80,60\n"})
    void brokenQuotingIsAnIoError(String row) {
        assertThrows(IOException.class, () -> service().parseBountyCsv(csv(row).toFile()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"# OCC bounty CSV v2,,\n", "# OCC bounty CSV v2\n# my note\n", "# my note\n# OCC bounty CSV v2\n"})
    void versionMarkerSurvivesSpreadsheetEdits(String marker) throws Exception {
        var parsed = service().parseBountyCsv(csv(marker + "A;B,80,60\n").toFile());

        assertEquals("A;B", parsed.getFirst().cardName);
    }
}
