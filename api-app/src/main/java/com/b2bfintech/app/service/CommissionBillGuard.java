package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.repository.BillPaymentRepository;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.organisation.entity.Commission;
import com.b2bfintech.organisation.entity.CommissionAmountRange;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A commission cannot be deactivated or deleted while its vendor still holds an unpaid bill on
 * that operator and amount range.
 */
@Service
public class CommissionBillGuard {

    private final BillPaymentRepository billPaymentRepository;
    private final BillRepository billRepository;

    public CommissionBillGuard(BillPaymentRepository billPaymentRepository, BillRepository billRepository) {
        this.billPaymentRepository = billPaymentRepository;
        this.billRepository = billRepository;
    }

    @Transactional(readOnly = true)
    public void assertClear(Commission commission) {
        List<BillPayment> candidates = billPaymentRepository.findAssignedToVendor(commission.getVendorId()).stream()
                .filter(payment -> payment.getOrgStatus() == BillPayment.OrgStatus.PENDING)
                .filter(payment -> commission.covers(payment.getBillAmount()))
                .toList();
        if (candidates.isEmpty()) {
            return;
        }
        Set<String> billIds = candidates.stream()
                .map(BillPayment::getBillId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, Bill> billsById = billIds.isEmpty()
                ? Map.of()
                : billRepository.findAllById(billIds).stream()
                        .collect(Collectors.toMap(Bill::getId, Function.identity(), (left, right) -> left));
        long waiting = candidates.stream()
                .filter(payment -> onOperator(billsById.get(payment.getBillId()), commission))
                .count();
        if (waiting > 0) {
            throw new BadRequestException(waiting == 1
                    ? commission.getVendorName() + " still has a bill waiting on this commission. Mark it paid or send it back first."
                    : commission.getVendorName() + " still has " + waiting
                            + " bills waiting on this commission. Mark them paid or send them back first.");
        }
    }

    private static boolean onOperator(Bill bill, Commission commission) {
        CommissionAmountRange range = commission.getAmountRange();
        if (bill == null || range == null || !range.getCategoryId().equals(bill.getCategoryId())) {
            return false;
        }
        if (bill.getOperatorId() != null && !bill.getOperatorId().isBlank()) {
            return range.getOperatorId().equals(bill.getOperatorId());
        }
        return range.getOperatorName().equalsIgnoreCase(bill.getOperatorName());
    }
}
