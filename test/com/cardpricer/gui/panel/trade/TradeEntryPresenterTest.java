package com.cardpricer.gui.panel.trade;

import com.cardpricer.model.Card;
import com.cardpricer.service.ScryfallApiService;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class TradeEntryPresenterTest {
    @Test void anEntryWaitsForAnOpenDialogToClose() throws Exception {
        var open = new AtomicBoolean(true);
        var delivered = new ArrayList<String>();
        var presenter = new TradeEntryPresenter((set, number) -> Optional.empty(), new ScryfallApiService());
        presenter.modalShowing = open::get;
        SwingUtilities.invokeAndWait(() -> presenter.submit(new Card("Held", "TST", "1"), card -> delivered.add(card.getName())));
        Thread.sleep(250);
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(delivered.isEmpty());
            assertTrue(presenter.hasPendingSubmissions());
            open.set(false);
        });
        for (int i = 0; i < 100 && delivered.isEmpty(); i++) Thread.sleep(20);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(List.of("Held"), delivered);
            presenter.close();
        });
    }
}
