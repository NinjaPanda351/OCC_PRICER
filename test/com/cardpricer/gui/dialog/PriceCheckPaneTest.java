package com.cardpricer.gui.dialog;

import com.cardpricer.exception.ScryfallApiException;
import com.cardpricer.model.Card;
import com.cardpricer.service.BuyRateService;
import com.cardpricer.service.CardRepository;
import com.cardpricer.service.ProviderCardMapper;
import com.cardpricer.service.ScryfallApiService;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.util.ArrayDeque;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class PriceCheckPaneTest {
    private final ArrayDeque<Runnable> live = new ArrayDeque<>();
    private final AtomicInteger calls = new AtomicInteger();
    private volatile boolean offline;
    private PriceCheckPane pane;

    private static Card card(String number, String price, String foil) {
        Card card = new Card("Card " + number, "TDM", number);
        card.setProviderId("id-" + number);
        card.setRarity("rare");
        card.setPrice(price);
        card.setFoilPrice(foil);
        card.setFinishes(java.util.List.of("nonfoil", "foil"));
        card.setPriceObservedAt(java.time.Instant.now().minus(java.time.Duration.ofDays(3)).toString());
        return card;
    }

    private final Card cached = card("3", "1.00", "2.00");
    private final Card other = card("4", "5.00", "6.00");
    private final CardRepository catalog = (set, number) -> number.equals("3") ? Optional.of(cached.copy())
            : number.equals("4") ? Optional.of(other.copy()) : Optional.empty();
    private final ScryfallApiService api = new ScryfallApiService() {
        @Override public JSONObject makeApiCall(String url) throws ScryfallApiException {
            calls.incrementAndGet();
            if (offline) throw new ScryfallApiException("offline");
            String number = url.endsWith("id-4") ? "4" : url.endsWith("id-3") ? "3" : "5";
            var json = ProviderCardMapper.toJson(card(number, "10.00", "20.00"));
            json.remove("price_observed_at");
            return json;
        }
    };

    private void open() throws Exception {
        SwingUtilities.invokeAndWait(() -> pane = new PriceCheckPane(catalog, api, new BuyRateService(),
                (c, f) -> true, live::add, () -> {}));
    }

    private void search(String text) throws Exception {
        SwingUtilities.invokeAndWait(() -> { pane.inputField.setText(text); pane.searchNow(); });
        for (int i = 0; i < 250; i++) {
            var done = new AtomicReference<Boolean>();
            SwingUtilities.invokeAndWait(() -> done.set(!pane.statusLabel.getText().startsWith("Searching")));
            if (done.get()) return;
            Thread.sleep(20);
        }
        fail("Lookup did not finish");
    }

    private void runLive() throws Exception {
        while (!live.isEmpty()) live.poll().run();
        SwingUtilities.invokeAndWait(() -> {});
    }

    @Test void catalogPriceShowsFirstThenLivePriceKeepsFinishAndCondition() throws Exception {
        open();
        search("TDM 3");
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("$1.00", pane.normalPriceLabel.getText());
            assertTrue(pane.sourceLabel.getText().startsWith("Catalog price, 3 days old"), pane.sourceLabel.getText());
            assertTrue(pane.addButton.isEnabled());
            pane.foilRadio.doClick();
            pane.conditionCombo.setSelectedItem("LP");
        });
        runLive();
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("$10.00", pane.normalPriceLabel.getText());
            assertEquals("Live price from Scryfall", pane.sourceLabel.getText());
            assertTrue(pane.foilRadio.isSelected());
            assertEquals("LP", pane.conditionCombo.getSelectedItem());
        });
        assertEquals(1, calls.get());
        assertEquals("1.00", cached.getPrice());
    }

    @Test void offlineSaysTheCatalogPriceIsUsedAndHowOld() throws Exception {
        offline = true;
        open();
        search("TDM 3");
        runLive();
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("Live price unavailable; using catalog price, 3 days old", pane.sourceLabel.getText());
            assertEquals("$1.00", pane.normalPriceLabel.getText());
            assertTrue(pane.addButton.isEnabled());
        });
    }

    @Test void aLateLiveAnswerNeverOverwritesANewerCard() throws Exception {
        open();
        search("TDM 3");
        Runnable stale = live.poll();
        search("TDM 4");
        stale.run(); // superseded before it started: no request
        SwingUtilities.invokeAndWait(() -> assertEquals("$5.00", pane.normalPriceLabel.getText()));
        assertEquals(0, calls.get());
        Runnable inFlight = live.poll();
        SwingUtilities.invokeAndWait(() -> {
            inFlight.run(); // fetched, but delivery is still queued behind this edit
            pane.inputField.setText("TDM 3");
        });
        SwingUtilities.invokeAndWait(() -> assertEquals("$5.00", pane.normalPriceLabel.getText()));
    }

    @Test void aCatalogMissAsksTheApiOnce() throws Exception {
        open();
        search("TDM 5");
        assertTrue(live.isEmpty());
        assertEquals(1, calls.get());
        SwingUtilities.invokeAndWait(() -> assertEquals("Live price from Scryfall", pane.sourceLabel.getText()));
    }

    @Test void newTextDisablesAddAndClearingItLeavesNoSearchingMessage() throws Exception {
        offline = true;
        open();
        search("TDM 3");
        SwingUtilities.invokeAndWait(() -> {
            pane.inputField.setText("TDM 34");
            assertFalse(pane.addButton.isEnabled(), "the previous card must not be addable");
            pane.searchNow(); // fails: offline and not in the catalog
            assertFalse(pane.addButton.isEnabled());
            pane.inputField.setText("");
            assertEquals(" ", pane.statusLabel.getText());
        });
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("\u2014", pane.normalPriceLabel.getText());
            pane.inputField.setText("TDM 4");
        });
        Thread.sleep(200);
        SwingUtilities.invokeAndWait(() -> assertNotEquals("Not found", pane.statusLabel.getText()));
    }
}
