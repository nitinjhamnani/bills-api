package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.entity.BillPaymentLog;
import com.b2bfintech.billing.entity.BillPaymentRejection;
import com.b2bfintech.billing.repository.BillPaymentRejectionRepository;
import com.b2bfintech.billing.repository.BillPaymentRepository;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.common.document.DocumentStorageService;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** The vendor records that they paid the biller. Paytrix still marks the payment paid after checking it. */
@Service
public class VendorPaymentService {

    private static final long MAX_PROOF_BYTES = 5L * 1024 * 1024;
    private static final Set<String> PROOF_TYPES = Set.of(
            "application/pdf", "image/png", "image/jpeg", "image/jpg", "image/webp");

    private final BillPaymentRepository billPaymentRepository;
    private final BillPaymentRejectionRepository rejectionRepository;
    private final BillRepository billRepository;
    private final BillActivityLogService activityLogService;
    private final ClientAccountGuard clientAccountGuard;
    private final CommissionAssignmentService commissionAssignmentService;
    private final DocumentStorageService storageService;
    private final TransactionTemplate txTemplate;

    @Autowired
    public VendorPaymentService(
            BillPaymentRepository billPaymentRepository, BillPaymentRejectionRepository rejectionRepository,
            BillRepository billRepository, BillActivityLogService activityLogService,
            ClientAccountGuard clientAccountGuard, CommissionAssignmentService commissionAssignmentService,
            DocumentStorageService storageService, PlatformTransactionManager transactionManager) {
        this.billPaymentRepository = billPaymentRepository;
        this.rejectionRepository = rejectionRepository;
        this.billRepository = billRepository;
        this.activityLogService = activityLogService;
        this.clientAccountGuard = clientAccountGuard;
        this.commissionAssignmentService = commissionAssignmentService;
        this.storageService = storageService;
        this.txTemplate = transactionManager == null ? null : new TransactionTemplate(transactionManager);
    }

    public VendorPaymentService(
            BillPaymentRepository billPaymentRepository, BillPaymentRejectionRepository rejectionRepository,
            BillRepository billRepository, BillActivityLogService activityLogService,
            ClientAccountGuard clientAccountGuard, CommissionAssignmentService commissionAssignmentService,
            DocumentStorageService storageService) {
        this(billPaymentRepository, rejectionRepository, billRepository, activityLogService,
                clientAccountGuard, commissionAssignmentService, storageService, null);
    }

    @Transactional(readOnly = true)
    public List<BillPayment> assigned(String vendorClientId) {
        return billPaymentRepository.findByAssignedVendorClientIdAndOrgStatusInOrderByAssignedAtDesc(
                vendorClientId,
                List.of(BillPayment.OrgStatus.PENDING, BillPayment.OrgStatus.IN_PROCESS, BillPayment.OrgStatus.PAID));
    }

    /** Bills the spreadsheet may change: still with this vendor, and chosen on the screen. */
    @Transactional(readOnly = true)
    public List<BillPayment> sheetBills(String vendorClientId, List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BadRequestException("Choose at least one bill");
        }
        Map<UUID, BillPayment> eligible = assigned(vendorClientId).stream()
                .filter(VendorPaymentService::stillWithVendor)
                .collect(Collectors.toMap(BillPayment::getId, payment -> payment, (left, right) -> left, LinkedHashMap::new));
        List<BillPayment> chosen = new ArrayList<>();
        for (UUID id : new LinkedHashSet<>(ids)) {
            BillPayment payment = eligible.get(id);
            if (payment == null) {
                throw new BadRequestException("Choose bills that are still with you");
            }
            chosen.add(payment);
        }
        return chosen;
    }

    private static boolean stillWithVendor(BillPayment payment) {
        BillPayment.VendorStage stage = payment.getVendorStage();
        return stage == null || stage == BillPayment.VendorStage.ASSIGNED
                || stage == BillPayment.VendorStage.IN_PROGRESS;
    }

    @Transactional
    public BillPayment markInProgress(String vendorClientId, UUID paymentId, String actor) {
        BillPayment payment = heldBy(vendorClientId, paymentId);
        if (billPaymentRepository.markVendorInProgress(paymentId, vendorClientId) == 0) {
            throw new BadRequestException("This bill is not waiting to be marked in progress");
        }
        payment.setBillAssignedToStatus(BillPayment.AssignedStatus.IN_PROGRESS);
        activityLogService.log(payment.getBillId(), payment.getId(), BillPaymentLog.EventType.VENDOR_IN_PROGRESS,
                "Vendor marked this bill in progress.", actor);
        return payment;
    }

    /**
     * The vendor paid the biller outside Paytrix. Proof of payment is uploaded outside the DB
     * transaction, and the state transition is persisted atomically inside {@link TransactionTemplate}.
     */
    public BillPayment markPaid(String vendorClientId, UUID paymentId, String transactionReference,
                                String bbpsReference, MultipartFile proof, String actor) {
        clientAccountGuard.requireActiveVendor(vendorClientId);
        String transaction = requireReference(transactionReference, "Enter the transaction reference number");
        String bbps = requireReference(bbpsReference, "Enter the BBPS reference");
        boolean hasProof = proof != null && !proof.isEmpty();
        if (hasProof) {
            validateProof(proof);
        }
        BillPayment precheck = heldBy(vendorClientId, paymentId);
        if (stage(precheck) != BillPayment.VendorStage.IN_PROGRESS) {
            throw new BadRequestException(stage(precheck) == BillPayment.VendorStage.ASSIGNED
                    ? "Mark this bill in progress before you mark it paid"
                    : "This bill has already moved on");
        }
        String proofKey = hasProof ? storageService.store(proof, vendorClientId) : null;
        return inTx(() -> {
            BillPayment payment = heldBy(vendorClientId, paymentId);
            if (stage(payment) != BillPayment.VendorStage.IN_PROGRESS) {
                throw new BadRequestException(stage(payment) == BillPayment.VendorStage.ASSIGNED
                        ? "Mark this bill in progress before you mark it paid"
                        : "This bill has already moved on");
            }
            Instant now = Instant.now();
            if (billPaymentRepository.markVendorPaid(paymentId, vendorClientId, now, transaction, bbps, proofKey) == 0) {
                throw new BadRequestException("This bill has already moved on");
            }
            if (proofKey != null) {
                payment.setPaymentProof(proofKey);
            }
            payment.setTransactionReferenceNumber(transaction);
            payment.setBbpsExternalReference(bbps);
            payment.setBillPaidOn(now);
            activityLogService.log(payment.getBillId(), payment.getId(), BillPaymentLog.EventType.VENDOR_MARKED_PAID,
                    "Vendor marked paid, transaction " + transaction + ", BBPS " + bbps, actor);
            MoneyActionLog.record("mark_paid", actor, payment.getId().toString());
            return payment;
        });
    }

    private <T> T inTx(Supplier<T> action) {
        if (txTemplate == null) {
            return action.get();
        }
        return txTemplate.execute(status -> action.get());
    }

    private static void validateProof(MultipartFile proof) {
        if (proof.getSize() > MAX_PROOF_BYTES) {
            throw new BadRequestException("The proof must be 5 MB or smaller");
        }
        String type = proof.getContentType() == null ? "" : proof.getContentType().toLowerCase();
        if (!PROOF_TYPES.contains(type)) {
            throw new BadRequestException("The proof must be a PDF, PNG, JPG, or WEBP file");
        }
    }

    /**
     * Classifies one spreadsheet row without writing it. {@code action} is IN_PROGRESS, PAID, or null
     * when the row should be left as it is. {@code error} is set when the row cannot be applied.
     */
    @Transactional(readOnly = true)
    public SheetDecision decide(String vendorClientId, String paymentIdRaw, String statusRaw,
                                String bbpsTransactionId, String externalTransactionId, Set<UUID> selectedIds) {
        if (paymentIdRaw == null || paymentIdRaw.isBlank()) {
            return new SheetDecision(null, "Payment id is missing");
        }
        UUID paymentId;
        try {
            paymentId = UUID.fromString(paymentIdRaw.trim());
        } catch (IllegalArgumentException ex) {
            return new SheetDecision(null, "Payment id is not valid");
        }
        if (selectedIds == null || !selectedIds.contains(paymentId)) {
            return new SheetDecision(null, "This bill was not selected");
        }
        BillPayment payment = billPaymentRepository.findById(paymentId).orElse(null);
        if (payment == null || payment.getAssignedVendorClientId() == null
                || !payment.getAssignedVendorClientId().equals(vendorClientId)) {
            return new SheetDecision(null, "This bill is not on your list");
        }
        String status = statusRaw == null ? "" : statusRaw.trim().toLowerCase().replace('_', ' ');
        if (status.isEmpty() || status.equals("unchanged")) {
            return new SheetDecision(null, null);
        }
        BillPayment.VendorStage stage = stage(payment);
        if (status.equals("in progress") || status.equals("inprogress")) {
            if (stage == BillPayment.VendorStage.IN_PROGRESS) {
                return new SheetDecision(null, null);
            }
            if (stage != BillPayment.VendorStage.ASSIGNED) {
                return new SheetDecision(null, "This bill cannot move backwards");
            }
            return new SheetDecision("IN_PROGRESS", null);
        }
        if (status.equals("paid")) {
            if (stage != BillPayment.VendorStage.IN_PROGRESS) {
                return new SheetDecision(null, stage == BillPayment.VendorStage.ASSIGNED
                        ? "Mark this bill in progress before you mark it paid"
                        : "This bill has already moved on");
            }
            String externalError = referenceError(externalTransactionId, "Enter the external transaction ID");
            if (externalError != null) {
                return new SheetDecision(null, externalError);
            }
            String bbpsError = referenceError(bbpsTransactionId, "Enter the BBPS transaction ID");
            if (bbpsError != null) {
                return new SheetDecision(null, bbpsError);
            }
            return new SheetDecision("PAID", null);
        }
        return new SheetDecision(null, "New status must be In progress");
    }

    public record SheetDecision(String action, String error) {
    }

    /**
     * Sends a still-pending assignment back. Status columns stay as they are. The vendor is
     * recorded so the next match cannot return the same payment to them.
     */
    @Transactional
    public BillPayment reject(String vendorClientId, UUID paymentId, String reason, String actor) {
        return rejectMany(vendorClientId, List.of(paymentId), reason, actor).get(0);
    }

    /** One reason is stored on every selected bill. Nothing is sent back unless every bill can be. */
    @Transactional
    public List<BillPayment> rejectMany(String vendorClientId, List<UUID> paymentIds, String reason, String actor) {
        clientAccountGuard.requireActiveVendor(vendorClientId);
        String trimmed = requireReason(reason);
        if (paymentIds == null || paymentIds.isEmpty()) {
            throw new BadRequestException("Choose at least one bill");
        }
        LinkedHashSet<UUID> uniqueIds = new LinkedHashSet<>(paymentIds);
        Map<UUID, BillPayment> byId = billPaymentRepository.findAllById(uniqueIds).stream()
                .collect(Collectors.toMap(BillPayment::getId, Function.identity(), (left, right) -> left));
        List<BillPayment> payments = new ArrayList<>();
        for (UUID paymentId : uniqueIds) {
            BillPayment payment = byId.get(paymentId);
            if (payment == null) {
                throw new ResourceNotFoundException("Bill payment not found");
            }
            if (payment.getAssignedVendorClientId() == null || !payment.getAssignedVendorClientId().equals(vendorClientId)) {
                throw new AccessDeniedException("One of these bills is not assigned to your account");
            }
            if (payment.getOrgStatus() != BillPayment.OrgStatus.PENDING) {
                throw new BadRequestException("Send back only bills that are still waiting for you");
            }
            payments.add(payment);
        }
        Set<String> billIds = payments.stream()
                .map(BillPayment::getBillId)
                .filter(id -> id != null && !id.isBlank())
                .collect(Collectors.toSet());
        Map<String, Bill> billsById = billIds.isEmpty()
                ? Map.of()
                : billRepository.findAllById(billIds).stream()
                        .collect(Collectors.toMap(Bill::getId, Function.identity(), (left, right) -> left));
        List<BillPayment> sent = new ArrayList<>();
        for (BillPayment payment : payments) {
            Bill bill = billsById.get(payment.getBillId());
            if (bill == null) {
                throw new ResourceNotFoundException("Bill not found");
            }
            sent.add(sendBack(vendorClientId, payment, bill, trimmed, actor));
        }
        return sent;
    }

    private BillPayment sendBack(String vendorClientId, BillPayment payment, Bill bill, String trimmed, String actor) {
        BillPaymentRejection rejection = new BillPaymentRejection();
        rejection.setBillPaymentId(payment.getId());
        rejection.setVendorClientId(vendorClientId);
        rejection.setReason(trimmed);
        rejection.setRejectedBy(actor);
        rejectionRepository.save(rejection);

        Instant now = Instant.now();
        if (billPaymentRepository.assignPayment(
                payment.getId(), BillPayment.AssignedTo.ORG, BillPayment.PAYTRIX_ID, BillPayment.PAYTRIX_NAME, now) == 0) {
            throw new BadRequestException("Send back only bills that are still waiting for you");
        }
        payment.assignToPaytrix(now);
        activityLogService.log(payment.getBillId(), payment.getId(), BillPaymentLog.EventType.VENDOR_REJECTED,
                "Sent back to Paytrix. " + trimmed, actor);

        Set<String> excluded = rejectionRepository.findByBillPaymentId(payment.getId()).stream()
                .map(BillPaymentRejection::getVendorClientId)
                .collect(Collectors.toSet());
        commissionAssignmentService.assignIfMatched(payment, bill, actor, excluded);
        return payment;
    }

    private BillPayment heldBy(String vendorClientId, UUID paymentId) {
        clientAccountGuard.requireActiveVendor(vendorClientId);
        BillPayment payment = billPaymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Bill payment not found"));
        if (payment.getAssignedVendorClientId() == null || !payment.getAssignedVendorClientId().equals(vendorClientId)) {
            throw new AccessDeniedException("This bill is not assigned to your account");
        }
        return payment;
    }

    private static BillPayment.VendorStage stage(BillPayment payment) {
        return payment.getVendorStage() == null ? BillPayment.VendorStage.ASSIGNED : payment.getVendorStage();
    }

    private static String referenceError(String reference, String missingMessage) {
        if (reference == null || reference.isBlank()) {
            return missingMessage;
        }
        if (reference.trim().length() > 120) {
            return "A reference must be 120 characters or less";
        }
        return null;
    }

    private static String requireReference(String reference, String missingMessage) {
        if (reference == null || reference.isBlank()) {
            throw new BadRequestException(missingMessage);
        }
        String trimmed = reference.trim();
        if (trimmed.length() > 120) {
            throw new BadRequestException("A reference must be 120 characters or less");
        }
        return trimmed;
    }

    private static String requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BadRequestException("Enter a reason for sending this bill back");
        }
        String trimmed = reason.trim();
        if (trimmed.length() > 300) {
            throw new BadRequestException("Reason must be 300 characters or less");
        }
        return trimmed;
    }
}
