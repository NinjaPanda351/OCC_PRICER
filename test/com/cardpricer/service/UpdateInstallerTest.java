package com.cardpricer.service;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class UpdateInstallerTest {
    private static final String NAME = "OCC_Card_Pricer_V6.0.0.msi";
    private static final String URL = "https://github.com/o/r/releases/download/v6.0.0/" + NAME;
    // SHA-256 of "abc"
    private static final String HASH = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    private static JSONObject release(String name, String url, String digest) {
        return new JSONObject().put("assets", new org.json.JSONArray().put(new JSONObject()
                .put("name", name).put("browser_download_url", url).put("digest", digest)));
    }

    @Test void picksOnlyThisVersionsHashedInstallerFromGitHub() {
        var found = UpdateInstaller.find(release(NAME, URL, "sha256:" + HASH), "6.0.0").orElseThrow();
        assertEquals(HASH, found.sha256());
        assertTrue(UpdateInstaller.find(release("OCC_Card_Pricer_V6.0.0.zip", URL, "sha256:" + HASH), "6.0.0").isEmpty());
        assertTrue(UpdateInstaller.find(release(NAME, URL, ""), "6.0.0").isEmpty());
        assertTrue(UpdateInstaller.find(release(NAME, "https://example.com/x.msi", "sha256:" + HASH), "6.0.0").isEmpty());
        assertTrue(UpdateInstaller.find(new JSONObject(), "6.0.0").isEmpty());
    }

    @Test void keepsADownloadOnlyWhenItsHashMatches(@TempDir Path directory) throws IOException {
        var installer = new UpdateInstaller.Installer(NAME, URI.create(URL), HASH, 3);
        assertThrows(IOException.class, () -> UpdateInstaller.save(
                new ByteArrayInputStream("abd".getBytes(StandardCharsets.UTF_8)), installer, directory));
        try (var files = Files.list(directory)) { assertEquals(0, files.count()); }

        Path saved = UpdateInstaller.save(
                new ByteArrayInputStream("abc".getBytes(StandardCharsets.UTF_8)), installer, directory);
        assertEquals(directory.resolve(NAME), saved);
        assertEquals("abc", Files.readString(saved));
    }

    @Test void helperScriptSurvivesWindowsCommandLineQuoting() {
        assertFalse(UpdateInstaller.SCRIPT.contains("\""));
    }
}
