package com.cardpricer.service;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.*;

/**
 * An OS file lock with an in-process guard. POSIX drops a process's locks on a file as soon as the
 * process closes <em>any</em> channel to it, so a refused thread must never open one.
 */
public final class SharedFileLock implements AutoCloseable {
    private static final Set<Object> HELD=new HashSet<>();
    private final Object key;
    private final FileChannel channel;
    private SharedFileLock(Object key,FileChannel channel) { this.key=key;this.channel=channel; }

    /** Returns null when this process or another one already holds the lock. */
    public static SharedFileLock tryAcquire(Path file) throws IOException {
        // Creating a missing file cannot release anything: nobody can hold a lock on it yet.
        try { Files.createFile(file); } catch(FileAlreadyExistsException present) { /* Never opened here. */ }
        // The file's identity sees through links and letter case. Windows has none, so use the real path.
        // The name is included in case a network filesystem reports one identity for different files.
        Object identity=Files.readAttributes(file,BasicFileAttributes.class).fileKey();
        Object key=identity!=null ? List.of(identity,file.getFileName().toString().toLowerCase(Locale.ROOT))
                : file.toRealPath().toString().toLowerCase(Locale.ROOT);
        synchronized(HELD) { if(!HELD.add(key)) return null; }
        FileChannel channel=null;
        boolean acquired=false;
        try {
            channel=FileChannel.open(file,StandardOpenOption.WRITE);
            try { acquired=channel.tryLock()!=null; }
            catch(OverlappingFileLockException busy) { acquired=false; }
            return acquired ? new SharedFileLock(key,channel) : null;
        } finally { if(!acquired) release(key,channel); }
    }
    /** Retries until the holder lets go; returns null if it has not within {@code wait}. */
    public static SharedFileLock acquire(Path file,Duration wait) throws IOException {
        long deadline=System.nanoTime()+wait.toNanos();
        while(true) {
            SharedFileLock lock=tryAcquire(file);
            if(lock!=null || System.nanoTime()-deadline>=0) return lock;
            try { Thread.sleep(20); }
            catch(InterruptedException interrupted) { Thread.currentThread().interrupt();throw new InterruptedIOException("Interrupted while waiting for a file lock"); }
        }
    }
    private static void release(Object key,FileChannel channel) throws IOException {
        try { if(channel!=null) channel.close(); } // Closing releases the lock.
        finally { synchronized(HELD) { HELD.remove(key); } }
    }
    @Override public void close() throws IOException { release(key,channel); }
}
