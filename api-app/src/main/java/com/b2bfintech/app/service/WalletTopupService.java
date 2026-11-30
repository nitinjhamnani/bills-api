package com.b2bfintech.app.service;

import com.b2bfintech.common.audit.AuditService;
import com.b2bfintech.common.document.DocumentStorageService;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.common.security.AuthenticatedUser;
import com.b2bfintech.wallet.entity.LedgerEntry;
import com.b2bfintech.wallet.entity.WalletTransactionRequest;
import com.b2bfintech.wallet.repository.WalletTransactionRequestRepository;
import com.b2bfintech.wallet.service.WalletService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * A corporate admin asks for a wallet top-up with the UTR and proof of the transfer. Paytrix
 * approves it, which credits the wallet, or rejects it.
 */
@Service
public class WalletTopupService {

    private static final long MAX_PROOF_BYTES = 5L * 1024 * 1024;
    private static final Set<String> PROOF_TYPES = Set.of(
            "application/pdf", "image/png", "image/jpeg", "image/jpg", "image/webp");

    private final WalletTransactionRequestRepository repository;
    private final WalletService walletService;
    private final AuditService auditService;
    private final MakerCheckerPolicy makerCheckerPolicy;
    private final DocumentStorageService storageService;
    private final TransactionTemplate txTemplate;

    @Autowired
    public WalletTopupService(WalletTransactionRequestRepository repository, WalletService walletService,
                              AuditService auditService, MakerCheckerPolicy makerCheckerPolicy,
                              DocumentStorageService storageService, PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.walletService = walletService;
        this.auditService = auditService;
        this.makerCheckerPolicy = makerCheckerPolicy;
        this.storageService = storageService;
        this.txTemplate = transactionManager == null ? null : new TransactionTemplate(transactionManager);
    }

    public WalletTopupService(WalletTransactionRequestRepository repository, WalletService walletService,
                              AuditService auditService, MakerCheckerPolicy makerCheckerPolicy,
                              DocumentStorageService storageService) {
        this(repository, walletService, auditService, makerCheckerPolicy, storageService, null);
    }

    /**
     * Validates inputs, uploads proof to object storage outside any DB transaction, and persists
     * the top-up request inside a short {@link TransactionTemplate} boundary.
     */
    public WalletTransactionRequest submit(String corpId, BigDecimal amount, WalletTransactionRequest.Mode mode,
                                           String utr, MultipartFile proof, AuthenticatedUser requester) {
        if (amount == null || amount.signum() <= 0) {
            throw new BadRequestException("Enter an amount greater than zero");
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new BadRequestException("The amount can have at most 2 decimal places");
        }
        if (mode == null) {
            throw new BadRequestException("Choose how you paid");
        }
        String trimmedUtr = utr == null ? "" : utr.trim();
        if (trimmedUtr.isEmpty()) {
            throw new BadRequestException("Enter the UTR or transaction id");
        }
        if (trimmedUtr.length() > 150) {
            throw new BadRequestException("The UTR must be 150 characters or less");
        }
        requireProof(proof);
        if (repository.existsByCorpIdAndUtrIgnoreCaseAndStatusNot(
                corpId, trimmedUtr, WalletTransactionRequest.Status.REJECTED)) {
            throw new BadRequestException("A top-up with this UTR has already been submitted");
        }
        String proofKey = storageService.store(proof, corpId);
        return inTx(() -> {
            if (repository.existsByCorpIdAndUtrIgnoreCaseAndStatusNot(
                    corpId, trimmedUtr, WalletTransactionRequest.Status.REJECTED)) {
                throw new BadRequestException("A top-up with this UTR has already been submitted");
            }
            WalletTransactionRequest request = new WalletTransactionRequest();
            request.setCorpId(corpId);
            request.setAmount(amount);
            request.setMode(mode);
            request.setUtr(trimmedUtr);
            request.setProof(proofKey);
            request.setCreatedBy(requester.displayName());
            request.setCreatedById(requester.userId());
            request.setStatus(WalletTransactionRequest.Status.PENDING);
            return repository.save(request);
        });
    }

    private <T> T inTx(Supplier<T> action) {
        if (txTemplate == null) {
            return action.get();
        }
        return txTemplate.execute(status -> action.get());
    }

    @Transactional
    public WalletTransactionRequest review(UUID requestId, boolean approve, AuthenticatedUser reviewer) {
        return review(requestId, approve, null, reviewer);
    }

    @Transactional
    public WalletTransactionRequest review(UUID requestId, boolean approve, String remarks, AuthenticatedUser reviewer) {
        WalletTransactionRequest request = repository.findForUpdate(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Top-up request not found"));
        if (request.getStatus() != WalletTransactionRequest.Status.PENDING) {
            throw new BadRequestException("This top-up request has already been reviewed");
        }
        makerCheckerPolicy.assertCanReviewTopup(reviewer, request.getAmount());
        String trimmedRemarks = (remarks == null || remarks.isBlank()) ? null : remarks.trim();
        if (trimmedRemarks != null && trimmedRemarks.length() > 500) {
            throw new BadRequestException("Remarks must be 500 characters or less");
        }
        request.setApprovedBy(reviewer.displayName());
        request.setApprovedById(reviewer.userId());
        request.setApprovedOn(Instant.now());
        request.setRemarks(trimmedRemarks);
        String remarkSuffix = trimmedRemarks != null ? " — " + trimmedRemarks : "";
        if (!approve) {
            request.setStatus(WalletTransactionRequest.Status.REJECTED);
            request = repository.save(request);
            auditService.record("TOPUP_REJECTED", "WalletTransactionRequest", request.getRequestId().toString(),
                    "rejected by " + reviewer.phoneNumber() + remarkSuffix);
            return request;
        }
        request.setStatus(WalletTransactionRequest.Status.APPROVED);
        request = repository.save(request);
        walletService.credit(request.getCorpId(), request.getAmount(), LedgerEntry.RECHARGE, reviewer.userId());
        auditService.record("TOPUP_APPROVED", "WalletTransactionRequest", request.getRequestId().toString(),
                "approved by " + reviewer.phoneNumber() + ", credited " + request.getAmount() + remarkSuffix);
        MoneyActionLog.record("wallet_approve", reviewer.userId(), request.getRequestId().toString());
        return request;
    }

    @Transactional(readOnly = true)
    public WalletTransactionRequest get(UUID requestId) {
        return repository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Top-up request not found"));
    }

    @Transactional(readOnly = true)
    public List<WalletTransactionRequest> listForClient(String corpId) {
        return repository.findByCorpIdOrderByCreatedDateDesc(corpId);
    }

    @Transactional(readOnly = true)
    public List<WalletTransactionRequest> listPending() {
        return repository.findByStatusOrderByCreatedDateAsc(WalletTransactionRequest.Status.PENDING);
    }

    @Transactional(readOnly = true)
    public long countPending() {
        return repository.countByStatus(WalletTransactionRequest.Status.PENDING);
    }

    @Transactional(readOnly = true)
    public long countPendingForClient(String corpId) {
        return repository.countByCorpIdAndStatus(corpId, WalletTransactionRequest.Status.PENDING);
    }

    private static void requireProof(MultipartFile proof) {
        if (proof == null || proof.isEmpty()) {
            throw new BadRequestException("Attach the proof of the transfer");
        }
        if (proof.getSize() > MAX_PROOF_BYTES) {
            throw new BadRequestException("The proof must be 5 MB or smaller");
        }
        String type = proof.getContentType() == null ? "" : proof.getContentType().toLowerCase();
        if (!PROOF_TYPES.contains(type)) {
            throw new BadRequestException("The proof must be a PDF, PNG, JPG, or WEBP file");
        }
    }
}
