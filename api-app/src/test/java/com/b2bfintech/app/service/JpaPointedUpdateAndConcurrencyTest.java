package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillDispute;
import com.b2bfintech.billing.entity.BillFetch;
import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.entity.VendorPayment;
import com.b2bfintech.billing.repository.BillDisputeRepository;
import com.b2bfintech.billing.repository.BillFetchRepository;
import com.b2bfintech.billing.repository.BillPaymentRepository;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.billing.repository.VendorPaymentRepository;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.security.AuthenticatedUser;
import com.b2bfintech.organisation.entity.ApprovalRule;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.repository.ApprovalRuleRepository;
import com.b2bfintech.organisation.repository.VendorDetailsRepository;
import com.b2bfintech.organisation.service.ApprovalRuleService;
import com.b2bfintech.organisation.service.CategoryEnablementService;
import com.b2bfintech.organisation.service.FeeConfigService;
import com.b2bfintech.platform.entity.BbpsCategoryEntity;
import com.b2bfintech.platform.repository.BbpsCategoryRepository;
import com.b2bfintech.wallet.entity.WalletAccount;
import com.b2bfintech.wallet.repository.LedgerEntryRepository;
import com.b2bfintech.wallet.repository.PlatformTransactionRepository;
import com.b2bfintech.wallet.repository.VendorTransactionRepository;
import com.b2bfintech.wallet.repository.WalletAccountRepository;
import com.b2bfintech.wallet.service.WalletService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JpaPointedUpdateAndConcurrencyTest {

    @Test
    void payDueRejectsConcurrentDoublePayBeforeDebitingWalletWhenAtomicClaimReturnsZero() {
        BillPaymentRepository billPaymentRepository = mock(BillPaymentRepository.class);
        BillFetchRepository billFetchRepository = mock(BillFetchRepository.class);
        BillRepository billRepository = mock(BillRepository.class);
        CategoryEnablementService categoryEnablementService = mock(CategoryEnablementService.class);
        FeeConfigService feeConfigService = mock(FeeConfigService.class);
        WalletService walletService = mock(WalletService.class);
        BillActivityLogService activityLogService = mock(BillActivityLogService.class);
        ClientAccountGuard clientAccountGuard = mock(ClientAccountGuard.class);
        CommissionAssignmentService commissionAssignmentService = mock(CommissionAssignmentService.class);
        CashbackAccrualService cashbackAccrualService = mock(CashbackAccrualService.class);
        BbpsCategoryRepository categoryRepository = mock(BbpsCategoryRepository.class);

        ClientPaymentService service = new ClientPaymentService(
                billPaymentRepository, billFetchRepository, billRepository,
                categoryEnablementService, feeConfigService, walletService,
                activityLogService, clientAccountGuard, commissionAssignmentService,
                cashbackAccrualService, categoryRepository);

        Client corporate = new Client();
        corporate.setId("COABC123");
        corporate.setClientName("Acme Corp");
        when(clientAccountGuard.requireActiveCorporate("COABC123")).thenReturn(corporate);

        UUID fetchId = UUID.randomUUID();
        UUID categoryPk = UUID.randomUUID();
        Bill bill = new Bill();
        bill.setBillId("BILL000001");
        bill.setSourceType(Bill.SourceType.CORP);
        bill.setSourceId("COABC123");
        bill.setCategoryId(categoryPk);
        bill.setCategoryName("Electricity");

        BillFetch fetch = new BillFetch();
        fetch.setBillFetchId(fetchId);
        fetch.setBillId("BILL000001");
        fetch.setFetchStatus(BillFetch.FetchStatus.SUCCESS);
        fetch.setBillStatus(BillFetch.BillStatus.DUE);
        fetch.setBillPaymentStatus(BillFetch.PaymentStatus.PENDING);
        fetch.setBillAmount(new BigDecimal("500.00"));

        BbpsCategoryEntity categoryEntity = new BbpsCategoryEntity();
        categoryEntity.setCategoryId("13");

        when(billFetchRepository.findById(fetchId)).thenReturn(Optional.of(fetch));
        when(billRepository.findById("BILL000001")).thenReturn(Optional.of(bill));
        when(billPaymentRepository.findByBillFetchBillFetchId(fetchId)).thenReturn(Optional.empty());
        when(categoryRepository.findById(categoryPk)).thenReturn(Optional.of(categoryEntity));
        // Simulate another concurrent thread winning the PENDING -> PAID atomic claim
        when(billFetchRepository.claimForPayment(fetchId)).thenReturn(0);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.payDue("COABC123", fetchId, "USR001"));
        assertEquals("This bill has already been paid", ex.getMessage());

        verify(walletService, never()).debit(any(), any(), any(), any());
        verify(billPaymentRepository, never()).save(any());
    }

    @Test
    void resolveDisputeRejectsConcurrentDoubleRefundBeforeCreditingWalletWhenAtomicUpdateReturnsZero() {
        BillDisputeRepository disputeRepository = mock(BillDisputeRepository.class);
        BillPaymentRepository billPaymentRepository = mock(BillPaymentRepository.class);
        WalletService walletService = mock(WalletService.class);
        BillRepository billRepository = mock(BillRepository.class);

        DisputeService service = new DisputeService(
                disputeRepository, billPaymentRepository, walletService, billRepository);

        UUID disputeId = UUID.randomUUID();
        BillDispute dispute = new BillDispute();
        dispute.setId(disputeId);
        dispute.setBillPaymentId(UUID.randomUUID());
        dispute.setStatus(BillDispute.Status.RAISED);

        when(disputeRepository.findById(disputeId)).thenReturn(Optional.of(dispute));
        when(disputeRepository.resolveOpenDispute(
                eq(disputeId), eq(BillDispute.Status.RESOLVED_VALID), any(), any(), any()))
                .thenReturn(0);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.resolve(disputeId, true, "Valid refund", "9000000001", "AD0001"));
        assertEquals("This dispute has already been resolved", ex.getMessage());

        verify(walletService, never()).credit(any(), any(), any(), any());
    }

    @Test
    void vendorSettlementAtomicGuardsPreventDuplicateVerifyReimburseAndCommissionClose() {
        BillPaymentRepository billPaymentRepository = mock(BillPaymentRepository.class);
        BillFetchRepository billFetchRepository = mock(BillFetchRepository.class);
        BillRepository billRepository = mock(BillRepository.class);
        BillFetchResolutionService fetchResolutionService = mock(BillFetchResolutionService.class);
        BillActivityLogService activityLogService = mock(BillActivityLogService.class);
        VendorPaymentRepository vendorPaymentRepository = mock(VendorPaymentRepository.class);
        CommissionAssignmentService commissionAssignmentService = mock(CommissionAssignmentService.class);
        WalletService walletService = mock(WalletService.class);
        VendorDetailsRepository vendorDetailsRepository = mock(VendorDetailsRepository.class);

        VendorSettlementService service = new VendorSettlementService(
                billPaymentRepository, billFetchRepository, billRepository, fetchResolutionService,
                activityLogService, vendorPaymentRepository, commissionAssignmentService,
                new ObjectMapper(), walletService, vendorDetailsRepository);

        AuthenticatedUser checker = new AuthenticatedUser(
                "CHK001", "9000000002", "public", "CHECKER", "Checker One", null, "CHK001", null);

        UUID paymentId = UUID.randomUUID();
        BillPayment payment = new BillPayment();
        payment.setId(paymentId);
        payment.setBillId("BILL000001");
        payment.setBillAmount(new BigDecimal("1000.00"));
        payment.assignToVendor("VDABC123", "Vendor One", Instant.now());
        payment.setBillPaidOn(Instant.now());
        payment.setVerified(false);

        Bill bill = new Bill();
        bill.setBillId("BILL000001");

        when(billPaymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));
        when(billRepository.findById("BILL000001")).thenReturn(Optional.of(bill));
        when(billPaymentRepository.markVerified(eq(paymentId), any(), eq("CHK001"), eq("Checker One")))
                .thenReturn(0);

        assertThrows(BadRequestException.class, () -> service.verifyOne(paymentId, "Manual check", checker));
        verify(vendorPaymentRepository, never()).save(any());

        // Atomic reimburse guard
        VendorPayment owed = new VendorPayment();
        owed.setId(UUID.randomUUID());
        owed.setBillPaymentId(paymentId);
        owed.setBillAmount(new BigDecimal("1000.00"));
        owed.setPaymentStatus(VendorPayment.PaymentStatus.PENDING);

        when(billPaymentRepository.findAllById(any())).thenReturn(List.of(payment));
        when(vendorPaymentRepository.findByBillPaymentIdIn(any())).thenReturn(List.of(owed));
        when(vendorPaymentRepository.markReimbursedByIds(any(), any(), any(), any(), any(), any())).thenReturn(0);

        assertThrows(BadRequestException.class,
                () -> service.reimburse("VDABC123", List.of(paymentId), "UTR-100", "NEFT", checker));
        verify(walletService, never()).recordVendorTransaction(any(), any(), any(), any());

        // Atomic commission receive guard
        owed.setPaymentStatus(VendorPayment.PaymentStatus.PAID);
        owed.setCommissionPercent(new BigDecimal("1.50"));
        owed.setCommissionReceived(false);
        when(billRepository.findAllById(any())).thenReturn(List.of(bill));
        when(vendorPaymentRepository.markCommissionReceivedByIds(any(), any(), any())).thenReturn(0);

        assertThrows(BadRequestException.class,
                () -> service.receiveSelected(List.of(paymentId), "COMM-200", "NEFT", checker));
        verify(walletService, never()).recordVendorTransaction(any(), any(), any(), any());
    }

    @Test
    void walletGetBalanceAndApprovalRuleGetPerformZeroDatabaseInsertsWhenMissing() {
        WalletAccountRepository walletAccountRepository = mock(WalletAccountRepository.class);
        LedgerEntryRepository ledgerEntryRepository = mock(LedgerEntryRepository.class);
        PlatformTransactionRepository platformTransactionRepository = mock(PlatformTransactionRepository.class);
        VendorTransactionRepository vendorTransactionRepository = mock(VendorTransactionRepository.class);

        WalletService walletService = new WalletService(
                walletAccountRepository,
                ledgerEntryRepository,
                mock(com.b2bfintech.wallet.service.WalletOwnerResolver.class),
                platformTransactionRepository,
                vendorTransactionRepository);
        when(walletAccountRepository.findByWalletUserId("CONEW001")).thenReturn(Optional.empty());

        BigDecimal balance = walletService.getBalance("CONEW001", WalletAccount.WalletType.WALLET);
        assertEquals(BigDecimal.ZERO, balance);
        verify(walletAccountRepository, never()).save(any());

        ApprovalRuleRepository approvalRuleRepository = mock(ApprovalRuleRepository.class);
        ApprovalRuleService approvalRuleService = new ApprovalRuleService(approvalRuleRepository);
        when(approvalRuleRepository.findByActionType(ApprovalRule.ActionType.BILL_PAYMENT)).thenReturn(Optional.empty());

        assertTrue(approvalRuleService.requiresApproval(ApprovalRule.ActionType.BILL_PAYMENT, new BigDecimal("50000.00")));
        verify(approvalRuleRepository, never()).save(any());
    }
}
