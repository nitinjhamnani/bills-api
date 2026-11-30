package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.BillDispute;
import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.repository.BillDisputeRepository;
import com.b2bfintech.billing.repository.BillPaymentRepository;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.wallet.entity.LedgerEntry;
import com.b2bfintech.wallet.service.WalletService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Customer-disputed bill payments, raised by a client and resolved by the organisation
 * (implementation plan &sect;8). A dispute resolved as "valid" refunds the bill payment's amount
 * back to the client's wallet.
 */
@Service
public class DisputeService {

    private static final List<BillDispute.Status> OPEN_STATUSES = List.of(
            BillDispute.Status.RAISED, BillDispute.Status.UNDER_REVIEW);

    private final BillDisputeRepository disputeRepository;
    private final BillPaymentRepository billPaymentRepository;
    private final WalletService walletService;
    private final BillRepository billRepository;

    public DisputeService(BillDisputeRepository disputeRepository, BillPaymentRepository billPaymentRepository,
                          WalletService walletService, BillRepository billRepository) {
        this.disputeRepository = disputeRepository;
        this.billPaymentRepository = billPaymentRepository;
        this.walletService = walletService;
        this.billRepository = billRepository;
    }

    @Transactional
    public BillDispute raise(UUID billPaymentId, String reason, String raisedBy, String expectedClientId) {
        BillPayment payment = billPaymentRepository.findById(billPaymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Bill payment not found"));
        if (expectedClientId != null && !expectedClientId.equals(payment.getClientId())) {
            throw new ResourceNotFoundException("Bill payment not found");
        }
        boolean hasOpenDispute = disputeRepository.findByBillPaymentId(billPaymentId).stream()
                .anyMatch(d -> d.getStatus() == BillDispute.Status.RAISED
                        || d.getStatus() == BillDispute.Status.UNDER_REVIEW);
        if (hasOpenDispute) {
            throw new BadRequestException("An open dispute already exists for this bill payment");
        }
        BillDispute dispute = new BillDispute();
        dispute.setBillPaymentId(billPaymentId);
        dispute.setReason(reason);
        dispute.setRaisedBy(raisedBy);
        return disputeRepository.save(dispute);
    }

    @Transactional
    public BillDispute resolve(UUID disputeId, boolean valid, String notes, String resolvedBy, String resolvedByUserId) {
        BillDispute dispute = disputeRepository.findById(disputeId)
                .orElseThrow(() -> new ResourceNotFoundException("Dispute not found"));
        BillDispute.Status nextStatus = valid ? BillDispute.Status.RESOLVED_VALID : BillDispute.Status.RESOLVED_INVALID;
        Instant now = Instant.now();
        if (disputeRepository.resolveOpenDispute(disputeId, nextStatus, notes, resolvedBy, now) == 0) {
            throw new BadRequestException("This dispute has already been resolved");
        }
        dispute.setResolutionNotes(notes);
        dispute.setResolvedBy(resolvedBy);
        dispute.setStatus(nextStatus);
        dispute.setUpdatedAt(now);

        if (valid) {
            BillPayment payment = billPaymentRepository.findById(dispute.getBillPaymentId())
                    .orElseThrow(() -> new ResourceNotFoundException("Bill payment not found"));
            String category = billRepository.findById(payment.getBillId())
                    .map(bill -> LedgerEntry.categoryOf(bill.getCategoryName()))
                    .orElseThrow(() -> new ResourceNotFoundException("Bill not found"));
            walletService.credit(payment.getClientId(), payment.getAmount(), category, resolvedByUserId);
        }
        return dispute;
    }

    @Transactional(readOnly = true)
    public List<BillDispute> listForBillPayment(UUID billPaymentId) {
        return disputeRepository.findByBillPaymentId(billPaymentId);
    }

    @Transactional(readOnly = true)
    public List<BillDispute> listAll() {
        return disputeRepository.findAllByOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public long countOpen() {
        return disputeRepository.countByStatusIn(OPEN_STATUSES);
    }
}
