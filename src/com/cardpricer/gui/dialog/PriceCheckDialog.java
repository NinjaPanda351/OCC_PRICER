package com.cardpricer.gui.dialog;

import com.cardpricer.model.Card;
import com.cardpricer.model.ParsedCode;
import com.cardpricer.service.BuyRateService;
import com.cardpricer.service.CardRepository;
import com.cardpricer.service.ScryfallApiService;
import com.cardpricer.service.ScryfallCatalogService;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;

/**
 * Non-modal singleton dialog for instant price and buy-offer lookup.
 * Triggered by Ctrl+Space from TradePanel; floats alongside the trade flow.
 *
 * <p>Input auto-detects card codes ({@code TDM 3}) and card names (fuzzy search).
 * Finish radio buttons are automatically disabled when prices are unavailable.
 * The "Add to Trade" button invokes the provided callback and resets the dialog.
 */
public class PriceCheckDialog extends JDialog {

    private static PriceCheckDialog INSTANCE;

    /**
     * Live price checks get their own single thread, so they never occupy the search threads trade entry needs.
     * One may wait; a newer one replaces it. Requests still go through the shared provider limiter.
     */
    private static final Executor LIVE_PRICES = livePrices();

    private static Executor livePrices() {
        var pool = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(1), task -> {
            var thread = new Thread(task, "price-check-live");
            thread.setDaemon(true);
            return thread;
        }, new ThreadPoolExecutor.DiscardOldestPolicy());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    private final PriceCheckPane pane;

    private PriceCheckDialog(Window owner, BiPredicate<Card, String> onAddToTrade) {
        super(owner, "Quick Price Check", ModalityType.MODELESS);
        pane = new PriceCheckPane(ScryfallCatalogService.getInstance(), new ScryfallApiService(), new BuyRateService(),
                onAddToTrade, LIVE_PRICES, this::dispose);
        setContentPane(pane);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setResizable(true);
        pack();
        // Room for the longest "Price source" line, which appears after the window is sized.
        setSize(Math.max(getWidth(), 520), getHeight());
        setLocationRelativeTo(owner);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                pane.close();
                INSTANCE = null;
            }
        });
    }

    /**
     * Opens (or brings to front) the price check dialog.
     * If already visible, clears input, updates the callback, and requests focus.
     *
     * @param owner        parent window for positioning
     * @param onAddToTrade callback invoked when "Add to Trade" is clicked;
     *                     receives the {@link Card} and the finish code
     *                     ({@code ""} normal, {@code "F"} foil, {@code "E"} etched)
     */
    public static void show(Window owner, BiPredicate<Card, String> onAddToTrade) {
        if (INSTANCE != null && INSTANCE.isVisible()) {
            INSTANCE.pane.onAddCallback = onAddToTrade;
            INSTANCE.pane.reset();
            INSTANCE.toFront();
            INSTANCE.requestFocus();
            INSTANCE.pane.inputField.requestFocusInWindow();
            return;
        }
        INSTANCE = new PriceCheckDialog(owner, onAddToTrade);
        INSTANCE.setVisible(true);
        INSTANCE.pane.inputField.requestFocusInWindow();
    }

    /** Same path as trade entry: local catalog first, API only as fallback. Returns a detached card. */
    static Card lookupCode(CardRepository catalog, ScryfallApiService api, ParsedCode code) throws Exception {
        return api.interactiveSearch(catalog).lookup(code).get();
    }
}
