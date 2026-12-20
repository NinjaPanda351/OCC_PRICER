package com.cardpricer.service;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RateConfigurationRepositoryTest {
    private static final String CATCH_ALL = "{\"thresholdMin\":\"0\",\"creditRate\":\"0.5\",\"checkRate\":\"0.4\"}";

    @TempDir
    Path temp;

    private static JSONObject config(String rate) {
        return new JSONObject()
                .put("rules", new org.json.JSONArray().put(new JSONObject(CATCH_ALL).put("creditRate", rate)));
    }

    private RateConfigurationRepository repository() {
        return new RateConfigurationRepository(temp.resolve("rates.json"));
    }

    private static String creditRate(Path file) throws IOException {
        return new JSONObject(Files.readString(file))
                .getJSONArray("rules")
                .getJSONObject(0)
                .getString("creditRate");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"rules\":[]}",
                "{\"rules\":\"none\"}",
                "{\"schema\":2,\"rules\":[" + CATCH_ALL + "]}",
                "{\"rules\":[1]}",
                "{\"rules\":[{\"thresholdMin\":\"0\",\"creditRate\":\"0.5\"}]}",
                "{\"rules\":[{\"thresholdMin\":\"1\",\"creditRate\":\"0.5\",\"checkRate\":\"0.4\"}]}",
                "{\"rules\":[{\"thresholdMin\":\"-1\",\"creditRate\":\"0.5\",\"checkRate\":\"0.4\"}]}",
                "{\"rules\":[{\"thresholdMin\":\"0\",\"creditRate\":\"0\",\"checkRate\":\"0.4\"}]}",
                "{\"rules\":[{\"thresholdMin\":\"0\",\"creditRate\":\"0.5\",\"checkRate\":\"1.01\"}]}",
                "{\"rules\":[" + CATCH_ALL + "," + CATCH_ALL + "]}",
                "{\"rules\":[" + CATCH_ALL + "],\"bounties\":[{\"cardName\":\" \",\"creditRate\":1,\"checkRate\":1}]}",
                "{\"rules\":[" + CATCH_ALL + "],\"bounties\":[{\"creditRate\":1,\"checkRate\":1}]}",
                "{\"rules\":[" + CATCH_ALL + "],\"bounties\":[{\"cardName\":\"A\",\"creditRate\":2,\"checkRate\":1}]}",
                "{\"rules\":[" + CATCH_ALL + "],\"bounties\":[\"A\"]}"
            })
    void invalidDocumentIsNeitherValidatedNorSaved(String document) {
        var data = new JSONObject(document);

        assertThrows(IOException.class, () -> RateConfigurationRepository.validate(data));
        assertThrows(IOException.class, () -> repository().save("", data));
        assertFalse(Files.exists(temp.resolve("rates.json")));
    }

    @Test
    void boundaryRatesAndOmittedBountiesAreValid() {
        var data = new JSONObject("{\"rules\":[{\"thresholdMin\":0.00,\"creditRate\":1,\"checkRate\":0.01}]}");

        assertDoesNotThrow(() -> RateConfigurationRepository.validate(data));
    }

    @Test
    void savingAdvancesRevisionsKeepsThePendingParentAndBacksUpThePreviousFile() throws Exception {
        var repository = repository();
        assertTrue(repository.read().isEmpty());
        var first = repository.save("", config("0.5"));
        Path shared = temp.resolve("shared.json");
        repository.sync(shared);
        var second = repository.save(first.getString("revision"), config("0.6"));
        var third = repository.save(second.getString("revision"), config("0.7"));

        assertNotEquals(second.getString("revision"), third.getString("revision"));
        assertEquals(first.getString("revision"), second.getString("parent"));
        assertEquals(first.getString("revision"), third.getString("parent"));
        assertTrue(third.getBoolean("pending"));
        assertEquals("0.6", creditRate(temp.resolve("rates.json.previous")));
        assertEquals("synced", repository.sync(shared));
        assertEquals("0.7", creditRate(shared));
        assertEquals("0.5", creditRate(temp.resolve("shared.json.previous")));
    }

    @Test
    void staleExpectedRevisionLeavesTheDocumentUntouched() throws Exception {
        var repository = repository();
        repository.save("", config("0.5"));
        String stored = Files.readString(repository.path());

        for (String stale : new String[] {"", "unknown"})
            assertThrows(IOException.class, () -> repository.save(stale, config("0.9")));

        assertEquals(stored, Files.readString(repository.path()));
    }

    @Test
    void aNewWorkstationWaitsForAnEmptyFolderThenAdoptsSharedRates() throws Exception {
        Path shared = temp.resolve("shared.json");
        var reader = new RateConfigurationRepository(temp.resolve("B.json"));
        assertEquals("synced", reader.sync(shared));
        assertFalse(Files.exists(shared));
        var writer = repository();
        writer.save("", config("0.8"));
        writer.sync(shared);

        assertEquals("synced", reader.sync(shared));

        assertEquals("0.8", creditRate(reader.path()));
        assertFalse(reader.read().getBoolean("pending"));
    }

    @Test
    void invalidSharedRatesAreNotAdopted() throws Exception {
        Path shared = temp.resolve("shared.json");
        Files.writeString(shared, config("5").put("revision", "bad").toString());
        var repository = repository();

        assertThrows(IOException.class, () -> repository.sync(shared));

        assertFalse(Files.exists(repository.path()));
    }

    @Test
    void theLocalFileCannotServeAsTheSharedFile() throws Exception {
        var repository = repository();
        repository.save("", config("0.5"));
        var review = repository.review(repository.path());

        assertThrows(IOException.class, () -> repository.sync(repository.path()));
        assertThrows(
                IOException.class, () -> repository.resolve(review, RateConfigurationRepository.Choice.LOCAL));
    }

    @Test
    void resolvingWithAnAbsentVersionIsRejected() throws Exception {
        var repository = repository();
        Path shared = temp.resolve("shared.json");
        repository.save("", config("0.5"));
        var review = repository.review(shared);

        assertEquals("", review.sharedDocument());
        assertThrows(
                IOException.class, () -> repository.resolve(review, RateConfigurationRepository.Choice.SHARED));
        assertFalse(Files.exists(shared));
    }

    @Test
    void reviewIsStaleAfterALocalSave() throws Exception {
        var repository = repository();
        Path shared = temp.resolve("shared.json");
        var first = repository.save("", config("0.5"));
        Files.writeString(shared, config("0.6").toString());
        var review = repository.review(shared);
        repository.save(first.getString("revision"), config("0.7"));

        assertThrows(
                IOException.class, () -> repository.resolve(review, RateConfigurationRepository.Choice.SHARED));

        assertEquals("0.7", creditRate(repository.path()));
        assertEquals("0.6", creditRate(shared));
    }

    @Test
    void choosingLocalRepairsAnUnreadableSharedFileAndKeepsItsOriginal() throws Exception {
        var repository = repository();
        Path shared = temp.resolve("shared.json");
        repository.save("", config("0.5"));
        Files.writeString(shared, "{broken");

        repository.resolve(repository.review(shared), RateConfigurationRepository.Choice.LOCAL);

        assertEquals("0.5", creditRate(shared));
        assertEquals("{broken", Files.readString(temp.resolve("shared.json.previous")));
        assertEquals("synced", repository.sync(shared));
    }
}
