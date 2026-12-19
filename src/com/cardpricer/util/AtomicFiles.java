package com.cardpricer.util;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class AtomicFiles {
    private AtomicFiles() {}
    public static void write(Path path, String text) throws IOException {
        path = path.toAbsolutePath();
        Files.createDirectories(path.getParent());
        Path temp = Files.createTempFile(path.getParent(), ".pending-", ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                ByteBuffer bytes = StandardCharsets.UTF_8.encode(text);
                while (bytes.hasRemaining()) channel.write(bytes);
                channel.force(true);
            }
            replace(temp, path);
        } finally { Files.deleteIfExists(temp); }
    }
    private static final java.util.Map<Path,Long> SWEPT = new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * Removes temporary files that {@link #write} could not clean up because the process was killed.
     * A day-old file cannot belong to a write still in progress, here or on another computer.
     */
    public static void removeAbandoned(Path directory) {
        long now = System.nanoTime();
        Path key = directory.toAbsolutePath().normalize();
        Long last = SWEPT.get(key);
        if ((last != null && now - last < java.util.concurrent.TimeUnit.HOURS.toNanos(1)) || !Files.isDirectory(key)) return;
        SWEPT.put(key, now);
        var cutoff = java.time.Instant.now().minus(java.time.Duration.ofDays(1));
        try (var files = Files.newDirectoryStream(key,
                file -> file.getFileName().toString().matches("\\.pending-\\d+\\.tmp"))) {
            for (Path file : files) try {
                var attributes = Files.readAttributes(file, java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attributes.isRegularFile() && attributes.lastModifiedTime().toInstant().isBefore(cutoff)) Files.deleteIfExists(file);
            } catch (IOException inUse) { /* A later sweep retries. */ }
        } catch (IOException | DirectoryIteratorException unavailable) { /* Housekeeping only. */ }
    }
    public static void replace(Path source, Path destination) throws IOException {
        // Fail closed when the filesystem cannot preserve the previous usable file atomically.
        Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
    public static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
