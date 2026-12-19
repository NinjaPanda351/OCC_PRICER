package com.cardpricer.gui.panel;

import com.cardpricer.exception.ScryfallApiException;
import com.cardpricer.gui.panel.trade.TradeEntryPresenter;
import com.cardpricer.gui.panel.trade.TradeTableModel;
import com.cardpricer.model.Card;
import com.cardpricer.service.ScryfallApiService;
import com.cardpricer.service.TradeSessionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Cards entered with Enter are added, in order, whatever happens while they are looked up. */
class TradeEntrySubmissionTest {
    private final Map<String, CountDownLatch> gates = new ConcurrentHashMap<>();
    private final List<String> errors = new ArrayList<>();
    private TradePanel panel;
    private JTextField field;
    private TradeTableModel model;
    private TradeEntryPresenter presenter;

    @BeforeEach void open() throws Exception {
        var api = new ScryfallApiService() {
            @Override public Card fetchCard(String set, String number) throws ScryfallApiException {
                try { assertTrue(gate(number).await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException e) { throw new AssertionError(e); }
                if (number.equals("9")) throw new ScryfallApiException("offline");
                Card card = new Card("Card " + number, "TST", number);
                card.setRarity("rare"); card.setPrice("1.00"); card.setFoilPrice("2.00");
                return card;
            }
        };
        SwingUtilities.invokeAndWait(() -> {
            panel = new TradePanel();
            clear();
            presenter = new TradeEntryPresenter((set, number) -> Optional.empty(), api);
            set("entryPresenter", presenter);
            field = (JTextField) get("cardCodeField");
            model = (TradeTableModel) get("tableModel");
            panel.lookupError = errors::add;
        });
    }

    @AfterEach void close() throws Exception {
        gates.values().forEach(CountDownLatch::countDown);
        SwingUtilities.invokeAndWait(() -> { clear(); panel.disposeResources(); TradeSessionService.clearAutosave(); });
    }

    @Test void releasingAnotherKeyOrTypingTheNextCodeDoesNotDropOrClobberAnything() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            enter("tst 1");
            assertEquals("", field.getText());
            key(KeyEvent.KEY_RELEASED, KeyEvent.VK_SHIFT);
            key(KeyEvent.KEY_RELEASED, KeyEvent.VK_ENTER); // stray release from a closed dialog
            field.setText("TS");
            key(KeyEvent.KEY_RELEASED, KeyEvent.VK_S);
        });
        gate("1").countDown();
        await(() -> model.getRowCount() == 1);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("TS", field.getText());
            assertEquals("Card 1", model.getValueAt(0, 2));
        });
    }

    @Test void quickEntriesArriveInOrderWithoutDoubleAdds() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            enter("tst 1");
            enter(""); // a double press of Enter
            enter("tst 2");
            enter("tst 9");
            enter("tst 3");
            enter("tst 1"); // a deliberate second copy
        });
        gate("3").countDown();
        gate("2").countDown();
        gate("9").countDown();
        Thread.sleep(100);
        SwingUtilities.invokeAndWait(() -> assertEquals(0, model.getRowCount(), "later cards wait for the first"));
        gate("1").countDown();
        await(() -> model.getRowCount() == 4);
        await(() -> !presenter.hasPendingSubmissions());
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(List.of("Card 1", "Card 2", "Card 3", "Card 1"),
                    java.util.stream.IntStream.range(0, 4).mapToObj(i -> model.getValueAt(i, 2)).toList());
            assertEquals(1, errors.size());
            assertTrue(errors.getFirst().contains("TST 9"), errors.getFirst());
        });
    }

    @Test void dialogsForLateResultsAreGuardedAgainstTypeAhead() throws Exception {
        var guarded = new ArrayList<Object>();
        SwingUtilities.invokeAndWait(() -> {
            panel.lookupError = message -> guarded.add(get("guardDialogs"));
            enter("tst 9");
        });
        gate("9").countDown();
        await(() -> !guarded.isEmpty());
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(List.of(true), guarded);
            assertEquals(false, get("guardDialogs"));
        });
    }

    @Test void resettingTheTradeCancelsCardsStillOnTheirWay() throws Exception {
        SwingUtilities.invokeAndWait(() -> { enter("tst 1"); enter("tst 2"); clear(); });
        gate("1").countDown();
        gate("2").countDown();
        Thread.sleep(150);
        SwingUtilities.invokeAndWait(() -> assertEquals(0, model.getRowCount()));
    }

    @Test void quantitiesAreLimitedPerLine() throws Exception {
        gate("1").countDown();
        SwingUtilities.invokeAndWait(() -> enter("tst 1"));
        await(() -> model.getRowCount() == 1);
        SwingUtilities.invokeAndWait(() -> {
            assertThrows(IllegalArgumentException.class, () -> model.setValueAt(999_999_999, 0, 4));
            model.setValueAt(9_999, 0, 4);
            assertEquals(9_999, model.getValueAt(0, 4));
        });
    }

    @Test void parkingOrSwitchingIsRefusedWhileACardIsStillOnItsWay() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            enter("tst 1");
            button(panel, "Save for later").doClick();
            button(panel, "Drafts").doClick();
            assertFalse(panel.editSavedTrade(null));
            assertEquals(3, errors.size());
            assertTrue(panel.hasPendingSubmissions());
        });
        gate("1").countDown();
        await(() -> model.getRowCount() == 1);
    }

    @Test void copyingACardKeepsItsTypedRate() throws Exception {
        gate("1").countDown();
        SwingUtilities.invokeAndWait(() -> enter("tst 1"));
        await(() -> model.getRowCount() == 1);
        SwingUtilities.invokeAndWait(() -> {
            @SuppressWarnings("unchecked") var cards = (List<com.cardpricer.model.TradeItem>) get("receivedCards");
            cards.getFirst().setRateOverride(new java.math.BigDecimal("0.90"), new java.math.BigDecimal("0.80"));
            ((javax.swing.JTable) get("cardTable")).setRowSelectionInterval(0, 0);
            try {
                var method = TradePanel.class.getDeclaredMethod("duplicateSelectedCard");
                method.setAccessible(true);
                method.invoke(panel);
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            assertEquals(2, cards.size());
            assertEquals(new java.math.BigDecimal("0.90"), cards.get(1).getCreditRateOverride());
            assertEquals(new java.math.BigDecimal("0.80"), cards.get(1).getCheckRateOverride());
        });
    }

    private static javax.swing.AbstractButton button(java.awt.Container root, String text) {
        var found = findButton(root, text);
        assertNotNull(found, text);
        return found;
    }

    private static javax.swing.AbstractButton findButton(java.awt.Container root, String text) {
        for (var child : root.getComponents()) {
            if (child instanceof javax.swing.AbstractButton b && text.equals(b.getText())) return b;
            if (child instanceof java.awt.Container c) {
                var found = findButton(c, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private CountDownLatch gate(String number) { return gates.computeIfAbsent(number, n -> new CountDownLatch(1)); }

    private void enter(String code) {
        field.setText(code);
        key(KeyEvent.KEY_PRESSED, KeyEvent.VK_ENTER);
        key(KeyEvent.KEY_RELEASED, KeyEvent.VK_ENTER);
    }

    private void key(int type, int code) {
        var event = new KeyEvent(field, type, System.currentTimeMillis(), 0, code, KeyEvent.CHAR_UNDEFINED);
        for (var listener : field.getKeyListeners()) {
            if (type == KeyEvent.KEY_PRESSED) listener.keyPressed(event); else listener.keyReleased(event);
        }
    }

    private void await(java.util.function.BooleanSupplier condition) throws Exception {
        for (int i = 0; i < 250; i++) {
            boolean[] met = {false};
            SwingUtilities.invokeAndWait(() -> met[0] = condition.getAsBoolean());
            if (met[0]) return;
            Thread.sleep(20);
        }
        fail("Timed out");
    }

    private void clear() {
        try {
            var method = TradePanel.class.getDeclaredMethod("clearTradeState");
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
