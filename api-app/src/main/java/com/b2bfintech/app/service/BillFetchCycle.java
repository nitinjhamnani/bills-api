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

    /**
     * The day a stored due should be looked at again: one month after it was generated
     * (or the day after due date when generated date is absent), floored to at least tomorrow
     * so historical/overdue bills never schedule a date in the past or re-poll on the same day.
     */
    public static LocalDate nextCycle(LocalDate generated, LocalDate due, LocalDate today) {
        LocalDate tomorrow = today.plusDays(1);
        LocalDate candidate;
        if (generated != null) {
            candidate = generated.plusMonths(1);
        } else if (due != null) {
            candidate = due.plusDays(1);
        } else {
            return tomorrow;
        }
        return candidate.isAfter(today) ? candidate : tomorrow;
    }

    /**
     * When the provider returns the exact same bill generated date as our current stored fetch:
     * if {@code generated + 1 month} is still in the future, hold until then; if {@code today}
     * has already reached or passed {@code generated + 1 month} (meaning the biller is a day or two
     * late generating the next cycle), check again tomorrow instead of skipping a whole month.
     */
    public static LocalDate nextLookForSameCycle(LocalDate generated, LocalDate today) {
        if (generated == null) {
            return today.plusDays(1);
        }
        LocalDate cycleTarget = generated.plusMonths(1);
        return cycleTarget.isAfter(today) ? cycleTarget : today.plusDays(1);
    }

    /**
     * While this fetch is the current cycle, do not call the provider before the returned day.
     * Empty when the latest fetch is not a positive amount.
     */
    public static LocalDate holdUntil(BillFetch latest, LocalDate today) {
        if (!positive(latest)) {
            return null;
        }
        LocalDate generated = latest.getBillGeneratedDate();
        if (generated != null) {
            return generated.plusMonths(1);
        }
        if (latest.getBillDueDate() != null) {
            return latest.getBillDueDate().plusDays(1);
        }
        return today.plusDays(1);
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
