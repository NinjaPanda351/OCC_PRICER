package com.cardpricer.service;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProviderCardMapperTest {
    @Test
    void nullTcgplayerIdsStayEmpty() {
        var card = ProviderCardMapper.fromJson(new JSONObject(
                "{\"name\":\"Bolt\",\"set\":\"m10\",\"collector_number\":\"146\","
                        + "\"tcgplayer_id\":null,\"tcgplayer_etched_id\":null}"));
        assertEquals("", card.getTcgplayerId());
        assertEquals("", card.getTcgplayerEtchedId());
    }
}
