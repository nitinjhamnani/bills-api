package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.CashbackPayment;
import com.b2bfintech.billing.entity.CashbackRedeemRequest;
import com.b2bfintech.billing.repository.CashbackPaymentRepository;
import com.b2bfintech.billing.repository.CashbackRedeemRequestRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** The three rewards figures shown on a dashboard: earned, waiting on approval, and still available. */
@Service
public class CashbackSummaryService {

    private final CashbackPaymentRepository payments;
    private final CashbackRedeemRequestRepository redeems;

    public CashbackSummaryService(CashbackPaymentRepository payments, CashbackRedeemRequestRepository redeems) {
        this.payments = payments;
        this.redeems = redeems;
    }

    @Transactional(readOnly = true)
    public Summary forCorporate(String corporateId) {
        if (corporateId == null || corporateId.isBlank()) {
            return summary(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
        return summary(
                payments.sumForCorporate(corporateId, CashbackPayment.PayeeType.CORPORATE),
                redeems.sumForCorporate(corporateId, CashbackRedeemRequest.OwnerType.CORPORATE, CashbackRedeemRequest.Status.PENDING),
                redeems.sumForCorporate(corporateId, CashbackRedeemRequest.OwnerType.CORPORATE, CashbackRedeemRequest.Status.APPROVED));
    }

    @Transactional(readOnly = true)
    public Summary forSalesperson(String userId) {
        if (userId == null || userId.isBlank()) {
            return summary(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
        return summary(
                payments.sumForAgent(userId, CashbackPayment.PayeeType.AGENT),
                redeems.sumForAgent(userId, CashbackRedeemRequest.Status.PENDING),
                redeems.sumForAgent(userId, CashbackRedeemRequest.Status.APPROVED));
    }

    private static Summary summary(BigDecimal earnedRaw, BigDecimal pendingRaw, BigDecimal approvedRaw) {
        BigDecimal earned = money(earnedRaw);
        BigDecimal pending = money(pendingRaw);
        BigDecimal approved = money(approvedRaw);
        BigDecimal left = earned.subtract(pending).subtract(approved);
        BigDecimal remaining = left.signum() < 0 ? money(BigDecimal.ZERO) : left;
        return new Summary(earned, pending, remaining);
    }

    private static BigDecimal money(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    public record Summary(BigDecimal earned, BigDecimal pendingApproval, BigDecimal remaining) {
    }
}
