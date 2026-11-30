package com.b2bfintech.app.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BillGenerationDayServiceTest {

    @Test
    void keepsTheEnglishWeekdayName() {
        assertEquals("Monday", BillGenerationDayService.dayName(LocalDate.of(2026, 11, 16)));
        assertEquals("Sunday", BillGenerationDayService.dayName(LocalDate.of(2026, 11, 22)));
    }
}
