package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.BillFetch;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BillFetchCycleTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

    @Test
    void waitsOneMonthAfterTheGeneratedDate() {
        BillFetch due = openDue(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 22));

        assertEquals(LocalDate.of(2026, 12, 16), BillFetchCycle.holdUntil(due, TODAY));
        assertEquals(LocalDate.of(2026, 12, 16), BillFetchCycle.nextCycle(due.getBillGeneratedDate(), due.getBillDueDate(), TODAY));
    }

    @Test
    void floorsHistoricalOrOverdueGeneratedDateToTomorrowSoItDoesNotRepollSameDay() {
        assertEquals(TODAY.plusDays(1), BillFetchCycle.nextCycle(LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 25), TODAY));
        assertEquals(TODAY.plusDays(1), BillFetchCycle.nextCycle(null, LocalDate.of(2026, 11, 29), TODAY));
    }

    @Test
    void usesTheDueDateOnlyWhenTheGeneratedDateIsMissing() {
        assertEquals(LocalDate.of(2026, 12, 1), BillFetchCycle.nextCycle(null, LocalDate.of(2026, 11, 30), TODAY));
        assertEquals(TODAY.plusDays(1), BillFetchCycle.nextCycle(null, null, TODAY));
    }

    @Test
    void sameCycleChecksTomorrowWhenBillerIsLateRollingOverMonthInsteadOfSkippingCycle() {
        LocalDate dec16 = LocalDate.of(2026, 12, 16);
        LocalDate nov16 = LocalDate.of(2026, 11, 16);

        assertEquals(dec16, BillFetchCycle.nextLookForSameCycle(nov16, LocalDate.of(2026, 11, 20)));
        assertEquals(LocalDate.of(2026, 12, 17), BillFetchCycle.nextLookForSameCycle(nov16, dec16));
    }

    @Test
    void aFailedFetchIsNotHeld() {
        BillFetch failed = new BillFetch();
        failed.setFetchStatus(BillFetch.FetchStatus.FAILED);
        failed.setBillAmount(new BigDecimal("100.00"));

        assertNull(BillFetchCycle.holdUntil(failed, TODAY));
        assertNull(BillFetchCycle.holdUntil(null, TODAY));
    }

    @Test
    void theSameBillDateDoesNotOpenAnotherRow() {
        BillFetch due = openDue(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 22));

        assertTrue(BillFetchCycle.sameCycle(due, LocalDate.of(2026, 11, 16)));
        assertFalse(BillFetchCycle.replacesUnpaid(due, true, LocalDate.of(2026, 11, 16)));
    }

    @Test
    void aLaterBillOrNothingDueReplacesAnUnpaidFetch() {
        BillFetch due = openDue(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 22));

        assertTrue(BillFetchCycle.replacesUnpaid(due, true, LocalDate.of(2026, 12, 16)));
        assertTrue(BillFetchCycle.replacesUnpaid(due, false, null));
    }

    @Test
    void aPaidFetchIsNotMarkedUnsettled() {
        BillFetch paid = openDue(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 22));
        paid.setBillPaymentStatus(BillFetch.PaymentStatus.PAID);

        assertFalse(BillFetchCycle.replacesUnpaid(paid, true, LocalDate.of(2026, 12, 16)));
        assertTrue(BillFetchCycle.sameCycle(paid, LocalDate.of(2026, 11, 16)));
    }

    private static BillFetch openDue(LocalDate generated, LocalDate due) {
        BillFetch fetch = new BillFetch();
        fetch.setFetchStatus(BillFetch.FetchStatus.SUCCESS);
        fetch.setBillStatus(BillFetch.BillStatus.DUE);
        fetch.setBillPaymentStatus(BillFetch.PaymentStatus.PENDING);
        fetch.setBillAmount(new BigDecimal("540.00"));
        fetch.setBillGeneratedDate(generated);
        fetch.setBillDueDate(due);
        return fetch;
    }
}
