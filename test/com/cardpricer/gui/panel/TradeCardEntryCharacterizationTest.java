package com.cardpricer.gui.panel;

import java.io.IOException;
import java.io.StringWriter;
import com.cardpricer.service.TradePosEncoder;
import com.cardpricer.service.SettlementEngine;
import com.cardpricer.exception.ScryfallApiException;
import com.cardpricer.gui.panel.trade.TradeEntryPresenter;
import com.cardpricer.gui.panel.trade.TradeTableModel;
import com.cardpricer.model.Card;
import com.cardpricer.model.TradeItem;
import com.cardpricer.service.ScryfallApiService;
import com.cardpricer.service.TradeSessionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.HeadlessException;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * How a typed code becomes a row: finishes, conditions, prices, failures and resets. A price or confirmation
 * dialog cannot be shown headless, so reaching one shows up as a {@link HeadlessException}.
 */
class TradeCardEntryCharacterizationTest {
    private final Map<String, CountDownLatch> held = new ConcurrentHashMap<>();
    private final AtomicInteger fetches = new AtomicInteger();
    private final List<String> errors = new ArrayList<>();
    private final CountDownLatch failed = new CountDownLatch(1);
    private final CountDownLatch uncaught = new CountDownLatch(1);
    private volatile Throwable uncaughtFailure;
    private Thread.UncaughtExceptionHandler previousHandler;
    private TradePanel panel;
    private JTextField field;
    private TradeTableModel model;
    private JComboBox<?> condition;
    private JLabel preview;
    private TradeEntryPresenter presenter;

    @BeforeEach void open() throws Exception {
        previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> { uncaughtFailure = failure; uncaught.countDown(); });
        var api = new ScryfallApiService() {
            @Override public Card fetchCard(String set, String number) throws ScryfallApiException {
                fetches.incrementAndGet();
                var gate = held.get(number);
                if (gate != null) await(gate);
                return switch (number) {
                    case "1" -> card(number, "1.00", "2.00", "3.00");
                    case "2" -> card(number, "1.00", null, null);
                    case "3" -> card(number, null, "2.00", null);
                    case "4" -> card(number, "150.00", null, null);
                    case "5" -> card(number, "1.00", null, null);
                    case "9" -> throw new ScryfallApiException("offline");
                    default -> throw new ScryfallApiException("Card not found");
                };
            }
        };
        SwingUtilities.invokeAndWait(() -> {
            panel = new TradePanel();
            invoke("clearTradeState");
            presenter = new TradeEntryPresenter((set, number) -> Optional.empty(), api);
            set("entryPresenter", presenter);
            field = (JTextField) get("cardCodeField");
            model = (TradeTableModel) get("tableModel");
            condition = (JComboBox<?>) get("workingConditionCombo");
            preview = (JLabel) get("cardPreviewLabel");
            panel.lookupError = message -> { errors.add(message); failed.countDown(); };
        });
    }

    @AfterEach void close() throws Exception {
        held.values().forEach(CountDownLatch::countDown);
        try {
            SwingUtilities.invokeAndWait(() -> { invoke("clearTradeState"); panel.disposeResources(); TradeSessionService.clearAutosave(); });
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previousHandler);
        }
    }

    @Test void finishCodesPickTheirOwnPrice() throws Exception {
        var rows = rows(4);
        SwingUtilities.invokeAndWait(() -> { enter("tst 1"); enter("tst 1f"); enter("tst 1e"); enter("tst 1 s"); });
        await(rows);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(List.of("", "F", "E", "S"), items().stream().map(TradeItem::getFinishType).toList());
            assertEquals(List.of("1.00", "2.00", "3.00", "2.00"),
                    items().stream().map(item -> item.getUnitPrice().toPlainString()).toList());
            for (var item : items()) {
                assertEquals("TST", item.getCard().getSetCode());
                assertEquals("1", item.getCard().getCollectorNumber());
            }
        });
    }

    @Test void aMissingFoilPriceIsAskedForBeforeAdding() throws Exception { assertAsksForPrice("tst 2f"); }

    @Test void aMissingEtchedPriceIsAskedForBeforeAdding() throws Exception { assertAsksForPrice("tst 2e"); }

    @Test void aMissingSurgePriceIsAskedForBeforeAdding() throws Exception { assertAsksForPrice("tst 2 s"); }

    @Test void aMissingNormalPriceIsAskedForBeforeAdding() throws Exception { assertAsksForPrice("tst 3"); }

    @Test void aCardThatIsNotFoundIsPricedByHand() throws Exception { assertAsksForPrice("tst 8"); }

    @Test void aHighValueCardIsConfirmedBeforeAdding() throws Exception { assertAsksForPrice("tst 4"); }

    @Test void aSearchedCardIsNotAddedUnderAnEarlierPreviewedCode() throws Exception {
        var shown = previewContaining("Card 1 ");
        SwingUtilities.invokeAndWait(() -> type("tst 1"));
        await(shown);
        var rows = rows(1);
        SwingUtilities.invokeAndWait(() -> {
            var picked = new Card("Picked from search", "TST", "5");
            picked.setRarity("rare");
            picked.setPrice("1.00");
            panel.takeSearchResult(picked, "", "NM");
            enter("tst 1"); // before any new preview arrives
        });
        await(rows);
        SwingUtilities.invokeAndWait(() -> assertEquals("1", items().getFirst().getCard().getCollectorNumber()));
    }

    @Test void cancellingThePriceOfAnUnknownCardPutsTheEntryBack() throws Exception { assertEntryReturns("tst 8", null); }

    @Test void cancellingAMissingFoilPricePutsTheEntryBack() throws Exception { assertEntryReturns("tst 2f", null); }

    @Test void aZeroPricePutsTheEntryBack() throws Exception { assertEntryReturns("tst 8", "0.00"); }

    private void assertEntryReturns(String code, String answer) throws Exception {
        var asked = new CountDownLatch(1);
        var gate = hold(code.substring(4, 5));
        SwingUtilities.invokeAndWait(() -> {
            try {
                var entry = get("cardEntry");
                var hook = entry.getClass().getDeclaredField("priceDialog");
                hook.setAccessible(true);
                hook.set(entry, (java.util.function.BiFunction<String, String, BigDecimal>) (title, message) -> {
                    asked.countDown();
                    return answer == null ? null : new BigDecimal(answer);
                });
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            enter(code);
        });
        gate.countDown();
        await(asked);
        // The invalid-price warning cannot be shown headless, so wait for the queue to drain either way
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(code, field.getText().toLowerCase(java.util.Locale.ROOT));
            assertEquals(0, model.getRowCount());
        });
    }

    @Test void aHandPricedCardKeepsTheTypedFinish() throws Exception {
        var rows = rows(3);
        SwingUtilities.invokeAndWait(() -> {
            answerPrices("4.00");
            enter("tst 8f");
            enter("tst 8e");
            enter("tst 8 s");
        });
        await(rows);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(List.of("F", "E", "S"), items().stream().map(TradeItem::getFinishType).toList());
            for (var item : items()) {
                assertEquals("MISC", item.getCard().getSetCode());
                var price = switch (item.getFinishType()) {
                    case "E" -> item.getCard().getEtchedPriceAsBigDecimal();
                    default -> item.getCard().getFoilPriceAsBigDecimal();
                };
                assertEquals("4.00", price.setScale(2).toPlainString());
                assertEquals("4.00", item.getUnitPrice().toPlainString());
            }
        });
    }

    @Test void theReceivingFileCarriesNoConditionTag() throws Exception {
        var rows = rows(2);
        SwingUtilities.invokeAndWait(() -> { enter("tst 1 lp"); enter("tst 1f mp"); });
        await(rows);
        SwingUtilities.invokeAndWait(() -> {
            var prices = items().stream().map(TradeItem::getUnitPrice).toList();
            var lines = new ArrayList<SettlementEngine.Line>();
            for (var price : prices)
                lines.add(new SettlementEngine.Line(Integer.toString(lines.size()), 1, price, price, price, true));
            var csv = new StringWriter();
            try {
                TradePosEncoder.write(csv, items(), prices,
                        new SettlementEngine().settle(lines, "credit", BigDecimal.ZERO, BigDecimal.ZERO));
            } catch (IOException e) { throw new AssertionError(e); }
            assertTrue(csv.toString().contains("TST 1F"), csv.toString());
            assertFalse(csv.toString().matches("(?s).*\\b(LP|MP|HP|DMG)\\b.*"), csv.toString());
        });
    }

    private void answerPrices(String answer) {
        try {
            var entry = get("cardEntry");
            var hook = entry.getClass().getDeclaredField("priceDialog");
            hook.setAccessible(true);
            hook.set(entry, (java.util.function.BiFunction<String, String, BigDecimal>) (title, message) ->
                    new BigDecimal(answer));
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private void assertAsksForPrice(String code) throws Exception {
        String number = code.substring(4, 5);
        var gate = hold(number);
        SwingUtilities.invokeAndWait(() -> enter(code));
        gate.countDown();
        await(uncaught);
        SwingUtilities.invokeAndWait(() -> {
            assertInstanceOf(HeadlessException.class, uncaughtFailure);
            assertEquals(0, model.getRowCount());
            assertTrue(errors.isEmpty(), errors.toString());
            assertFalse(presenter.hasPendingSubmissions());
            assertEquals(false, get("isRefreshingSummary"));
        });
    }

    @Test void miscAndUnreadableInputOpenTheirDialogsAndStayInTheField() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (String typed : new String[]{"misc", "MTG  Misc", "nonsense", "some card mp"}) {
                field.setText(typed);
                assertThrows(HeadlessException.class, () -> key(KeyEvent.KEY_PRESSED, KeyEvent.VK_ENTER, KeyEvent.VK_ENTER), typed);
                assertEquals(typed, field.getText());
            }
            field.setText("   ");
            assertDoesNotThrow(() -> key(KeyEvent.KEY_PRESSED, KeyEvent.VK_ENTER, KeyEvent.VK_ENTER));
            assertEquals(0, model.getRowCount());
            assertEquals(0, fetches.get());
        });
    }

    @Test void aConditionTypedAfterTheCodeAppliesToThatCardOnly() throws Exception {
        var gate = hold("1");
        var rows = rows(2);
        SwingUtilities.invokeAndWait(() -> field.setText("tst 1 lp"));
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("LP", condition.getSelectedItem());
            key(KeyEvent.KEY_PRESSED, KeyEvent.VK_ENTER, KeyEvent.VK_ENTER);
            assertEquals("", field.getText());
            assertEquals("NM", condition.getSelectedItem());
            assertEquals("Loading TST 1 lp...", preview.getText());
            enter("tst 1");
        });
        gate.countDown();
        await(rows);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("LP", model.getValueAt(0, 3));
            assertEquals("NM", model.getValueAt(1, 3));
        });
    }

    @Test void aFailedLookupPutsTheEntryBack() throws Exception {
        var gate = hold("9");
        SwingUtilities.invokeAndWait(() -> enter("tst 9 mp"));
        gate.countDown();
        await(failed);
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("TST 9 mp", field.getText());
            assertEquals("MP", condition.getSelectedItem());
            assertEquals("Not added: TST 9 mp", preview.getText());
            assertEquals(List.of("Card lookup failed for TST 9 mp: offline"), errors);
            assertEquals(0, model.getRowCount());
        });
    }

    @Test void aFailedLookupLeavesTheNextCodeBeingTypedAlone() throws Exception {
        var gate = hold("9");
        SwingUtilities.invokeAndWait(() -> { enter("tst 9 mp"); field.setText("TS"); });
        gate.countDown();
        await(failed);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("TS", field.getText());
            assertEquals("NM", condition.getSelectedItem());
        });
    }

    @Test void aCardFromAnEarlierTradeIsNotAddedToTheNextOne() throws Exception {
        var gate = hold("1");
        var rows = rows(1);
        SwingUtilities.invokeAndWait(() -> {
            enter("tst 1");
            invoke("clearTradeState");
            enter("tst 5");
        });
        gate.countDown();
        await(rows);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(1, model.getRowCount());
            assertEquals("Card 5", model.getValueAt(0, 2));
            assertEquals("", field.getText());
        });
    }

    @Test void anEntryWhoseTradeChangedIsDroppedWithoutRestoringIt() throws Exception {
        var gate = hold("1");
        var rows = rows(1);
        SwingUtilities.invokeAndWait(() -> {
            enter("tst 1");
            set("draftGeneration", (long) get("draftGeneration") + 1);
            enter("tst 5");
        });
        gate.countDown();
        await(rows);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(1, model.getRowCount());
            assertEquals("Card 5", model.getValueAt(0, 2));
            assertEquals("", field.getText());
        });
    }

    @Test void clearingAnEmptyTradeCancelsTheCardOnItsWay() throws Exception {
        var gate = hold("1");
        var rows = rows(1);
        SwingUtilities.invokeAndWait(() -> {
            enter("tst 1");
            invoke("clearAll");
            assertFalse(presenter.hasPendingSubmissions());
            assertEquals("Enter a card code above...", preview.getText());
            enter("tst 5");
        });
        gate.countDown();
        await(rows);
        SwingUtilities.invokeAndWait(() -> assertEquals("Card 5", model.getValueAt(0, 2)));
    }

    @Test void theShownPreviewIsAddedOnEnterWithoutWaiting() throws Exception {
        var shown = previewContaining("(Foil)");
        SwingUtilities.invokeAndWait(() -> type("tst 1f"));
        await(shown);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("Card 1 (Foil) - $2.00 [TST Rare]", preview.getText());
            key(KeyEvent.KEY_PRESSED, KeyEvent.VK_ENTER, KeyEvent.VK_ENTER);
            assertEquals(1, model.getRowCount());
            assertEquals("F", items().getFirst().getFinishType());
            assertEquals("", field.getText());
            assertEquals("Enter a card code above...", preview.getText());
            assertEquals(1, fetches.get());
        });
    }

    @Test void aPreviewNamesEachFinish() throws Exception {
        for (String[] expected : new String[][]{{"tst 1", "(Normal) - $1.00"}, {"tst 1e", "(Etched) - $3.00"},
                {"tst 1 s", "(Surge Foil) - $2.00"}}) {
            var shown = previewContaining(expected[1]);
            SwingUtilities.invokeAndWait(() -> type(expected[0]));
            await(shown);
        }
    }

    @Test void aPreviewWithoutAPriceStillAsksOnEnter() throws Exception {
        var shown = previewContaining("(Foil)");
        SwingUtilities.invokeAndWait(() -> type("tst 2f"));
        await(shown);
        SwingUtilities.invokeAndWait(() -> {
            assertThrows(HeadlessException.class, () -> key(KeyEvent.KEY_PRESSED, KeyEvent.VK_ENTER, KeyEvent.VK_ENTER));
            assertEquals(0, model.getRowCount());
        });
    }

    @Test void importedCardsKeepTheirFinishAndAskedPrice() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var asked = new ArrayList<String>();
            panel.priceAsker = (card, finish) -> { asked.add(finish); return new BigDecimal("4.00"); };
            assertTrue(panel.addFetchedCard(card("2", "1.00", null, null), "E", "TST"));
            assertTrue(panel.addFetchedCard(card("2", "1.00", null, null), "S", "TST"));
            assertTrue(panel.addFetchedCard(card("3", null, "2.00", null), "", "TST"));
            assertEquals(List.of("E", "S", ""), asked);
            assertEquals(List.of("E", "S", ""), items().stream().map(TradeItem::getFinishType).toList());
            for (var item : items()) assertEquals(new BigDecimal("4.00"), item.getUnitPrice());
            panel.priceAsker = (card, finish) -> BigDecimal.ZERO;
            assertFalse(panel.addFetchedCard(card("2", "1.00", null, null), "F", "TST"));
            assertEquals(3, model.getRowCount());
        });
    }

    private static Card card(String number, String price, String foil, String etched) {
        Card card = new Card("Card " + number, "TST", number);
        card.setRarity("rare");
        if (price != null) card.setPrice(price);
        if (foil != null) card.setFoilPrice(foil);
        if (etched != null) card.setEtchedPrice(etched);
        return card;
    }

    private CountDownLatch hold(String number) {
        var gate = new CountDownLatch(1);
        held.put(number, gate);
        return gate;
    }

    private CountDownLatch rows(int count) throws Exception {
        var latch = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> model.addTableModelListener(e -> { if (model.getRowCount() == count) latch.countDown(); }));
        return latch;
    }

    private CountDownLatch previewContaining(String text) throws Exception {
        var latch = new CountDownLatch(1);
        Predicate<String> matches = shown -> shown.contains(text);
        SwingUtilities.invokeAndWait(() -> preview.addPropertyChangeListener("text",
                e -> { if (matches.test(preview.getText())) latch.countDown(); }));
        return latch;
    }

    private static void await(CountDownLatch latch) {
        try { assertTrue(latch.await(5, TimeUnit.SECONDS), "Timed out"); }
        catch (InterruptedException e) { throw new AssertionError(e); }
    }

    @SuppressWarnings("unchecked")
    private List<TradeItem> items() { return (List<TradeItem>) get("receivedCards"); }

    /** Types a code and releases a key, which schedules the preview. */
    private void type(String code) {
        field.setText(code);
        key(KeyEvent.KEY_RELEASED, KeyEvent.VK_A);
    }

    private void enter(String code) {
        field.setText(code);
        key(KeyEvent.KEY_PRESSED, KeyEvent.VK_ENTER, KeyEvent.VK_ENTER);
    }

    private void key(int type, int code) {
        var event = new KeyEvent(field, type, System.currentTimeMillis(), 0, code, KeyEvent.CHAR_UNDEFINED);
        for (var listener : field.getKeyListeners()) {
            if (type == KeyEvent.KEY_PRESSED) listener.keyPressed(event); else listener.keyReleased(event);
        }
    }

    /** A press followed by the release of the same key. */
    private void key(int type, int pressed, int released) {
        key(type, pressed);
        key(KeyEvent.KEY_RELEASED, released);
    }

    private void invoke(String name) {
        try {
            var method = TradePanel.class.getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(panel);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private Object get(String name) {
        try { var f = TradePanel.class.getDeclaredField(name); f.setAccessible(true); return f.get(panel); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private void set(String name, Object value) {
        try { var f = TradePanel.class.getDeclaredField(name); f.setAccessible(true); f.set(panel, value); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
}
