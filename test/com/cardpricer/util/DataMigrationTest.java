package com.cardpricer.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DataMigrationTest {
    @TempDir Path directory;

    @Test
    void migratedFilesAreNeitherRestoredNorReportedAsConflicts() throws Exception {
        Path source = Files.createDirectories(directory.resolve("data"));
        Path destination = directory.resolve("home");
        Files.writeString(source.resolve("deleted.txt"), "a");
        Files.writeString(source.resolve("changed.txt"), "b");
        DataMigration.migrate(source, destination);

        Files.delete(destination.resolve("deleted.txt"));
        Files.writeString(destination.resolve("changed.txt"), "edited");
        Files.writeString(source.resolve("new.txt"), "c");
        DataMigration.migrate(source, destination);

        assertFalse(Files.exists(destination.resolve("deleted.txt")));
        assertEquals("edited", Files.readString(destination.resolve("changed.txt")));
        assertEquals("c", Files.readString(destination.resolve("new.txt")));
    }
}
