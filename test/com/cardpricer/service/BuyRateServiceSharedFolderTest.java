package com.cardpricer.service;

import static org.junit.jupiter.api.Assertions.*;

import com.cardpricer.model.BuyRateRule;
import com.cardpricer.testsupport.MemoryPreferencesFactory;
import com.cardpricer.util.AppDataDirectory;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The no-argument service uses the JVM-wide data directory and preferences, so each test moves any
 * existing rate files aside and restores them afterwards.
 */
class BuyRateServiceSharedFolderTest {
    private static final String NO_FOLDER = "saved locally (no shared folder)";
    private static final List<String> FILES = List.of(
            "buy_rates_local.json", "buy_rates_local.json.previous", "buy_rates_local.json.synced");

    @TempDir
    Path temp;

    private Preferences preferences;
    private Path config;
    private final List<String> setAside = new ArrayList<>();

    @BeforeEach
    void isolate() throws IOException {
        // Never run against a real workstation's preferences or data.
        assertEquals(
                MemoryPreferencesFactory.class.getName(), System.getProperty("java.util.prefs.PreferencesFactory"));
        assertNotNull(System.getProperty("cardpricer.dataDir"));
        preferences = Preferences.userRoot().node("/com/cardpricer/gui/panel");
        clearPreferences();
        config = AppDataDirectory.config().toPath();
        for (String name : FILES) {
            if (Files.exists(config.resolve(name))) {
                Files.move(config.resolve(name), temp.resolve("aside-" + name));
                setAside.add(name);
            }
        }
    }

    @AfterEach
    void restore() throws IOException {
        clearPreferences();
        // Replace the rates this test published process-wide with the defaults.
        Path local = config.resolve("buy_rates_local.json");
        Files.writeString(
                local,
                "{\"revision\":\"defaults-50-40-v1\",\"rules\":[{\"thresholdMin\":0,\"creditRate\":0.5,\"checkRate\":0.4}]}");
        new BuyRateService(local);
        for (String name : FILES) {
            Files.deleteIfExists(config.resolve(name));
            if (setAside.contains(name))
                Files.move(temp.resolve("aside-" + name), config.resolve(name), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void clearPreferences() {
        preferences.remove("shared.trades.folder");
        preferences.remove("buy.rate.rules");
        preferences.remove("buy.rate.bounties");
    }

    /** Waits for the constructor's or a save's background poll, which must finish before a folder is set. */
    private static void awaitBackgroundPoll(BuyRateService service) {
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            while (!NO_FOLDER.equals(service.getSyncStatus())) Thread.onSpinWait();
        });
    }

    private static List<BuyRateRule> flat(String credit) {
        return List.of(new BuyRateRule(BigDecimal.ZERO, new BigDecimal(credit), new BigDecimal("0.4")));
    }

    private static BigDecimal creditFor100(BuyRateService service) {
        return service.computePayout("TST", "1", "Card", new BigDecimal("100")).creditPayout();
    }

    private void useSharedFolder(Path folder) {
        preferences.put("shared.trades.folder", folder.toString());
    }

    @Test
    void legacyPreferenceRatesAreMigratedIntoTheLocalFile() {
        preferences.put("buy.rate.rules", "[{\"thresholdMin\":\"0\",\"creditRate\":\"0.65\",\"checkRate\":\"0.45\"}]");
        preferences.put(
                "buy.rate.bounties", "[{\"cardName\":\"Sol Ring\",\"creditRate\":\"0.9\",\"checkRate\":\"0.8\"}]");

        var service = new BuyRateService();
        awaitBackgroundPoll(service);

        assertEquals(new BigDecimal("65.00"), creditFor100(service));
        assertEquals("Sol Ring", service.getBounties().getFirst().cardName);
        assertTrue(Files.exists(config.resolve("buy_rates_local.json")));
    }

    @Test
    void invalidLegacyPreferenceRatesStopStartupWithoutWritingAFile() {
        preferences.put("buy.rate.rules", "[{\"thresholdMin\":\"5\",\"creditRate\":\"0.6\",\"checkRate\":\"0.4\"}]");

        assertThrows(java.io.UncheckedIOException.class, BuyRateService::new);

        assertFalse(Files.exists(config.resolve("buy_rates_local.json")));
    }

    @Test
    void reviewingWithoutASharedFolderIsAnError() {
        var service = new BuyRateService();
        awaitBackgroundPoll(service);

        assertThrows(IOException.class, service::reviewSharedRates);
    }

    @Test
    void pollingPublishesSavedRatesToTheSharedFolder() throws Exception {
        var service = new BuyRateService();
        awaitBackgroundPoll(service);
        service.saveRules(flat("0.7"));
        awaitBackgroundPoll(service);
        useSharedFolder(temp);
        int generation = BuyRateService.getSaveGeneration();

        service.pollSharedFolder();

        assertEquals("synced", service.getSyncStatus());
        assertTrue(BuyRateService.getSaveGeneration() > generation);
        assertFalse(new JSONObject(Files.readString(temp.resolve("buy_rates.json"))).getBoolean("pending"));
    }

    @Test
    void anUnreachableSharedFolderLeavesTheSaveWaiting() {
        var service = new BuyRateService();
        awaitBackgroundPoll(service);
        service.saveRules(flat("0.7"));
        awaitBackgroundPoll(service);
        useSharedFolder(temp.resolve("offline"));

        service.pollSharedFolder();

        assertTrue(service.getSyncStatus().startsWith("pending sync: "), service.getSyncStatus());
        assertFalse(Files.exists(temp.resolve("offline")));
        assertEquals(new BigDecimal("70.00"), creditFor100(service));
    }

    @Test
    void resolvingAReviewAdoptsTheChosenSharedRates() throws Exception {
        var service = new BuyRateService();
        awaitBackgroundPoll(service);
        service.saveRules(flat("0.7"));
        awaitBackgroundPoll(service);
        Files.writeString(
                temp.resolve("buy_rates.json"),
                "{\"rules\":[{\"thresholdMin\":0,\"creditRate\":0.8,\"checkRate\":0.4}]}");
        useSharedFolder(temp);
        int generation = BuyRateService.getSaveGeneration();

        service.resolveSharedRates(service.reviewSharedRates(), RateConfigurationRepository.Choice.SHARED);

        assertEquals(new BigDecimal("80.00"), creditFor100(service));
        assertEquals("synced", service.getSyncStatus());
        assertTrue(BuyRateService.getSaveGeneration() > generation);
    }
}
