package com.cardpricer.util;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ImportNameTest {
    @Test
    void buildsDateAndInitials() {
        var date = LocalDate.of(2026, 3, 7);
        assertEquals("030726MTGJFAB", ImportName.of(date, "joe fausto", "Ann  Marie Brown"));
        assertEquals("030726MTGJOOB", ImportName.of(date, "Joe", "O'Brien"));
        assertEquals("030726MTGJF", ImportName.of(date, "Joe Fausto", ""));
        assertEquals("030726MTG", ImportName.of(date, "Unknown", "N/A"));
    }
}
