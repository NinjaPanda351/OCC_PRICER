package com.cardpricer.gui.panel.files;

import com.cardpricer.service.TradeDeletionService;
import com.cardpricer.service.TradeHistoryService;
import java.io.File;
import java.nio.file.Path;

/** Small helpers shared by the File Manager's tabs. */
public final class FileSupport {
    private FileSupport() {}

    static boolean isCsvImport(File file) {
        return file.isFile() && file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".csv");
    }

    static String formatFileSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(java.util.Locale.ROOT, "%.1f KB", bytes / 1024.0);
        return String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    /** Parses a size string produced by {@link #formatFileSize} back to bytes for numeric sorting. */
    private static long parseSizeBytes(String s) {
        try {
            if (s.endsWith(" B"))  return Long.parseLong(s.replace(" B", "").trim());
            if (s.endsWith(" KB")) return (long)(Double.parseDouble(s.replace(" KB", "").trim()) * 1024);
            if (s.endsWith(" MB")) return (long)(Double.parseDouble(s.replace(" MB", "").trim()) * 1024 * 1024);
        } catch (Exception ignored) {}
        return 0;
    }

    /** Comparator for size strings: numeric order rather than lexicographic. */
    static int compareSizeStrings(Object a, Object b) {
        return Long.compare(parseSizeBytes(a.toString()), parseSizeBytes(b.toString()));
    }

    public static String errorMessage(Throwable error) {
        while (error.getCause()!=null) error=error.getCause();
        return error.getMessage();
    }

    public static TradeDeletionService deletionService(String shared) throws Exception {
        Path local=com.cardpricer.util.AppDataDirectory.trades().toPath();
        return new TradeDeletionService(TradeHistoryService.repository(local.toString()),local,
                shared==null || shared.isBlank() ? null : Path.of(shared));
    }
}
