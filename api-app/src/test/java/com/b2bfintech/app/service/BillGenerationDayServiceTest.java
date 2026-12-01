package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillGenerationDay;
import com.b2bfintech.billing.repository.BillGenerationDayRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BillGenerationDayServiceTest {

    @Test
    void keepsTheEnglishWeekdayName() {
        assertEquals("Monday", BillGenerationDayService.dayName(LocalDate.of(2026, 11, 16)));
        assertEquals("Sunday", BillGenerationDayService.dayName(LocalDate.of(2026, 11, 22)));
    }

    @Test
    void trimsOperatorIdAndSwallowsConcurrentDuplicateInsertSafely() {
        BillGenerationDayRepository repository = mock(BillGenerationDayRepository.class);
        BillGenerationDayService service = new BillGenerationDayService(repository, null);

        UUID catId = UUID.randomUUID();
        Bill bill = new Bill();
        bill.setCategoryId(catId);
        bill.setCategoryName("Electricity");
        bill.setOperatorId("  MSEDC0000MAH01  ");
        bill.setOperatorName("MSEDCL");

        when(repository.existsByCategoryIdAndOperatorIdAndDayNumberAndDayName(
                catId, "MSEDC0000MAH01", 16, "Monday")).thenReturn(false);
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));

        assertDoesNotThrow(() -> service.record(bill, LocalDate.of(2026, 11, 16)));

        ArgumentCaptor<BillGenerationDay> captor = ArgumentCaptor.forClass(BillGenerationDay.class);
        verify(repository).saveAndFlush(captor.capture());
        assertEquals("MSEDC0000MAH01", captor.getValue().getOperatorId());
        assertEquals(16, captor.getValue().getDayNumber());
        assertEquals("Monday", captor.getValue().getDayName());

        BillGenerationDayRepository seenRepo = mock(BillGenerationDayRepository.class);
        when(seenRepo.existsByCategoryIdAndOperatorIdAndDayNumberAndDayName(
                catId, "MSEDC0000MAH01", 16, "Monday")).thenReturn(true);
        new BillGenerationDayService(seenRepo, null).record(bill, LocalDate.of(2026, 11, 16));
        verify(seenRepo, never()).saveAndFlush(any());
    }
}
