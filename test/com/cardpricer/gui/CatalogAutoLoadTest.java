package com.cardpricer.gui;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CatalogAutoLoadTest {
    @Test void anUnreadableCatalogIsStillDownloaded() throws Exception {
        for (boolean stale : new boolean[]{true, false}) {
            List<String> steps = new ArrayList<>();
            MainSwingApplication.loadOrDownload(stale, () -> { throw new IOException("corrupt"); }, () -> steps.add("download"));
            assertEquals(List.of("download"), steps);
        }
    }

    @Test void aReadableCatalogIsDownloadedOnlyWhenStale() throws Exception {
        List<String> steps = new ArrayList<>();
        MainSwingApplication.loadOrDownload(false, () -> steps.add("load"), () -> steps.add("download"));
        MainSwingApplication.loadOrDownload(true, () -> steps.add("load"), () -> steps.add("download"));
        assertEquals(List.of("load", "load", "download"), steps);
    }
}
