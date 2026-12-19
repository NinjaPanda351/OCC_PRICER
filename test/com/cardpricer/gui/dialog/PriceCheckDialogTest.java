package com.cardpricer.gui.dialog;

import com.cardpricer.exception.ScryfallApiException;
import com.cardpricer.model.Card;
import com.cardpricer.service.CardRepository;
import com.cardpricer.service.ScryfallApiService;
import com.cardpricer.util.CardCodeParser;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PriceCheckDialogTest {
    @Test
    void catalogHitMakesNoApiCallAndReturnsADetachedCard() throws Exception {
        Card cached = new Card("Cached", "TDM", "3");
        cached.setPrice("1.00");
        CardRepository catalog = (set, number) -> set.equals("tdm") && number.equals("3")
                ? Optional.of(cached) : Optional.empty();
        var calls = new AtomicInteger();
        var api = new ScryfallApiService() {
            @Override public JSONObject makeApiCall(String url) throws ScryfallApiException {
                calls.incrementAndGet();
                throw new ScryfallApiException("offline");
            }
        };

        Card found = PriceCheckDialog.lookupCode(catalog, api, CardCodeParser.parse("TDM 3"));

        assertEquals("Cached", found.getName());
        assertEquals("1.00", found.getPrice());
        assertNotSame(cached, found);
        assertEquals(0, calls.get());
    }
}
