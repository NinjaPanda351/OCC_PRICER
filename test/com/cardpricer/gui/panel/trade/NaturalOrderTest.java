package com.cardpricer.gui.panel.trade;

import org.junit.jupiter.api.Test;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class NaturalOrderTest {
    @Test void digitRunsCompareAsNumbers() {
        assertEquals(java.util.List.of("ARB 1", "TDM 2", "TDM 2f", "TDM 11"),
                Stream.of("TDM 11", "TDM 2f", "ARB 1", "TDM 2").sorted(NaturalOrder.COMPARATOR).toList());
        assertEquals(0, NaturalOrder.COMPARATOR.compare("TDM 007", "TDM 7"));
    }
}
