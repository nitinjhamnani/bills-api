package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.BillFetch;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;

/** When the next automatic fetch may call the provider. Dates are India civil dates. */
public final class BillFetchCycle {

    public static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private BillFetchCycle() {
    }

    /** The day a stored due should be looked at again: one month after it was generated. */
    public static LocalDate nextCycle(LocalDate generated, LocalDate due, LocalDate today) {
        if (generated != null) {
            return generated.plusMonths(1);
        }
        if (due != null) {
            return due.plusDays(1);
        }
        return today.plusDays(1);
    }

    /**
     * While this fetch is the current cycle, do not call the provider before the returned day.
     * Empty when the latest fetch is not a positive amount.
     */
    public static LocalDate holdUntil(BillFetch latest, LocalDate today) {
        if (!positive(latest)) {
            return null;
        }
        return nextCycle(latest.getBillGeneratedDate(), latest.getBillDueDate(), today);
    }

    /** The latest positive fetch and the new reply are the same bill, so no second row is stored. */
    public static boolean sameCycle(BillFetch latest, LocalDate incomingGenerated) {
        return positive(latest)
                && latest.getBillGeneratedDate() != null
                && latest.getBillGeneratedDate().equals(incomingGenerated);
    }

    /**
     * A later generated date, or a reply with nothing due, replaces an unpaid fetch.
     * The same bill date does not.
     */
    public static boolean replacesUnpaid(BillFetch open, boolean incomingDue, LocalDate incomingGenerated) {
        if (!openDue(open)) {
            return false;
        }
        if (!incomingDue) {
            return true;
        }
        LocalDate previous = open.getBillGeneratedDate();
        return incomingGenerated != null && (previous == null || incomingGenerated.isAfter(previous));
    }

    private static boolean openDue(BillFetch fetch) {
        return positive(fetch)
                && fetch.getFetchStatus() == BillFetch.FetchStatus.SUCCESS
                && fetch.getBillPaymentStatus() == BillFetch.PaymentStatus.PENDING;
    }

    private static boolean positive(BillFetch fetch) {
        BigDecimal amount = fetch == null ? null : fetch.getBillAmount();
        return amount != null && amount.signum() > 0
                && fetch.getFetchStatus() == BillFetch.FetchStatus.SUCCESS;
    }
}
