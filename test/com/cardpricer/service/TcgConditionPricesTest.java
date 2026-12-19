package com.cardpricer.service;

import com.cardpricer.model.Card;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TcgConditionPricesTest {
    private static final String SKUS = "{\"products\":{\"32656\":{\"1\":{\"cnd\":\"LP\",\"var\":\"Normal\",\"lng\":\"EN\",\"mkt\":2.5,\"cnt\":25}}}}";
    private static final String CARDS = "{\"products\":[{\"id\":32656,\"scryfall_id\":\"bolt\"}]}";
    @TempDir Path directory;

    private static Card bolt(String savedId) {
        var card = new Card("Lightning Bolt", "M10", "146");
        card.setProviderId("bolt");
        card.setTcgplayerIds(savedId, "");
        return card;
    }

    private static UncheckedIOException offline() {
        return new UncheckedIOException(new java.io.IOException("offline"));
    }

    @Test
    void aFailedRefreshServesTheOldFileWithoutRetryingAtOnce() throws Exception {
        var old = FileTime.from(Instant.now().minus(Duration.ofDays(2)));
        Files.writeString(directory.resolve("68.tsv"), "32656\tLP\tNormal\t2.50\t\t\t25\n");
        Files.writeString(directory.resolve("68.ids.tsv"), "");
        Files.setLastModifiedTime(directory.resolve("68.tsv"), old);
        var fetches = new AtomicInteger();
        var loaded = new Semaphore(0);
        var prices = new TcgConditionPrices(directory, url -> { fetches.incrementAndGet(); throw offline(); });
        prices.useSetIds(Map.of("M10", 68));
        prices.onLoaded(() -> { prices.find(bolt("32656"), "", "LP"); loaded.release(); });
        prices.find(bolt("32656"), "", "LP");
        assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
        assertFalse(loaded.tryAcquire(300, TimeUnit.MILLISECONDS), "the listener's lookup must not reload");
        assertTrue(prices.find(bolt("32656"), "", "LP").found());
        assertEquals(1, fetches.get());
    }

    @Test
    void aSetWithoutItsCardListIsServedButNotFresh() throws Exception {
        var cardFetches = new AtomicInteger();
        var loaded = new Semaphore(0);
        var prices = new TcgConditionPrices(directory, url -> {
            if (url.endsWith("/skus")) return SKUS;
            if (cardFetches.incrementAndGet() == 1) throw offline();
            return CARDS;
        });
        prices.useSetIds(Map.of("M10", 68));
        prices.onLoaded(loaded::release);
        prices.find(bolt("32656"), "", "LP");
        assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
        assertTrue(prices.find(bolt("32656"), "", "LP").found());
        assertFalse(prices.find(bolt(""), "", "LP").found());
        assertFalse(Files.exists(directory.resolve("68.ids.tsv")));
        assertFalse(loaded.tryAcquire(300, TimeUnit.MILLISECONDS), "no retry before the throttle expires");
        assertEquals(1, cardFetches.get());

        // Forget the failure, as if the retry interval had passed.
        var failedAt = TcgConditionPrices.class.getDeclaredField("failedAt");
        failedAt.setAccessible(true);
        ((Map<?, ?>) failedAt.get(prices)).clear();
        prices.find(bolt(""), "", "LP");
        assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
        assertEquals(2, cardFetches.get());
        assertTrue(prices.find(bolt(""), "", "LP").found());
    }
}
