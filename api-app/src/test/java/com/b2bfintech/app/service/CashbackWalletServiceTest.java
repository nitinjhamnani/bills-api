package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.CashbackPayment;
import com.b2bfintech.billing.entity.CashbackRedeemRequest;
import com.b2bfintech.billing.repository.BillDisputeRepository;
import com.b2bfintech.billing.repository.BillFetchRepository;
import com.b2bfintech.billing.repository.BillPaymentLogRepository;
import com.b2bfintech.billing.repository.BillPaymentRejectionRepository;
import com.b2bfintech.billing.repository.BillPaymentRepository;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.billing.repository.CashbackPaymentRepository;
import com.b2bfintech.billing.repository.CashbackRedeemRequestRepository;
import com.b2bfintech.billing.repository.VendorPaymentRepository;
import com.b2bfintech.client.repository.SupportTicketMessageRepository;
import com.b2bfintech.client.repository.SupportTicketReadRepository;
import com.b2bfintech.client.repository.SupportTicketRepository;
import com.b2bfintech.common.audit.AuditLogRepository;
import com.b2bfintech.common.audit.AuditService;
import com.b2bfintech.common.document.DocumentRepository;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.security.AuthenticatedUser;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.entity.CorpDetails;
import com.b2bfintech.organisation.repository.AppUserRepository;
import com.b2bfintech.organisation.repository.BranchMembershipRepository;
import com.b2bfintech.organisation.repository.BranchRepository;
import com.b2bfintech.organisation.repository.CashbackLogRepository;
import com.b2bfintech.organisation.repository.CashbackRepository;
import com.b2bfintech.organisation.repository.ClientCategoryConfigRepository;
import com.b2bfintech.organisation.repository.CorpDetailsRepository;
import com.b2bfintech.organisation.repository.VendorAssignmentUsageRepository;
import com.b2bfintech.organisation.service.ClientService;
import com.b2bfintech.platform.repository.AuthSessionRepository;
import com.b2bfintech.platform.service.AuthSessionService;
import com.b2bfintech.wallet.entity.LedgerEntry;
import com.b2bfintech.wallet.repository.LedgerEntryRepository;
import com.b2bfintech.wallet.repository.PlatformTransactionRepository;
import com.b2bfintech.wallet.repository.WalletAccountRepository;
import com.b2bfintech.wallet.repository.WalletTransactionRequestRepository;
import com.b2bfintech.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CashbackWalletServiceTest {

    @Test
    void requestCorporateLocksCorporateRowBeforeCheckingRemainingBalance() {
        CashbackPaymentRepository payments = mock(CashbackPaymentRepository.class);
        CashbackRedeemRequestRepository redeems = mock(CashbackRedeemRequestRepository.class);
        BillPaymentRepository billPayments = mock(BillPaymentRepository.class);
        WalletService walletService = mock(WalletService.class);
        ClientService clients = mock(ClientService.class);
        CorpDetailsRepository corps = mock(CorpDetailsRepository.class);
        AppUserRepository users = mock(AppUserRepository.class);

        CashbackWalletService service = new CashbackWalletService(
                payments, redeems, billPayments, walletService, clients, corps, users);

        CorpDetails lockedCorp = new CorpDetails();
        lockedCorp.setCorpId("CORP0001");
        when(corps.lockById("CORP0001")).thenReturn(Optional.of(lockedCorp));
        when(payments.sumForCorporate("CORP0001", CashbackPayment.PayeeType.CORPORATE))
                .thenReturn(new BigDecimal("100.00"));
        when(redeems.sumForCorporate("CORP0001", CashbackRedeemRequest.OwnerType.CORPORATE, CashbackRedeemRequest.Status.PENDING))
                .thenReturn(new BigDecimal("40.00"));
        when(redeems.sumForCorporate("CORP0001", CashbackRedeemRequest.OwnerType.CORPORATE, CashbackRedeemRequest.Status.APPROVED))
                .thenReturn(new BigDecimal("20.00"));

        BadRequestException overRequest = assertThrows(BadRequestException.class,
                () -> service.requestCorporate("CORP0001", "50.00", "ADD_TO_WALLET", "US0001"));
        assertEquals("You can request up to ₹40.00", overRequest.getMessage());

        InOrder order = inOrder(corps, payments, redeems);
        order.verify(corps).lockById("CORP0001");
        order.verify(payments).sumForCorporate("CORP0001", CashbackPayment.PayeeType.CORPORATE);
        verify(redeems, never()).save(any());
    }

    @Test
    void approveLocksRequestAndOwnerAndRejectsOverApprovalBeforeCreditingWallet() {
        CashbackPaymentRepository payments = mock(CashbackPaymentRepository.class);
        CashbackRedeemRequestRepository redeems = mock(CashbackRedeemRequestRepository.class);
        BillPaymentRepository billPayments = mock(BillPaymentRepository.class);
        WalletService walletService = mock(WalletService.class);
        ClientService clients = mock(ClientService.class);
        CorpDetailsRepository corps = mock(CorpDetailsRepository.class);
        AppUserRepository users = mock(AppUserRepository.class);

        CashbackWalletService service = new CashbackWalletService(
                payments, redeems, billPayments, walletService, clients, corps, users);

        UUID requestId = UUID.randomUUID();
        CashbackRedeemRequest pending = new CashbackRedeemRequest();
        pending.setId(requestId);
        pending.setOwnerType(CashbackRedeemRequest.OwnerType.CORPORATE);
        pending.setCorporateId("CORP0001");
        pending.setRequestType(CashbackRedeemRequest.RequestType.ADD_TO_WALLET);
        pending.setAmount(new BigDecimal("75.00"));
        pending.setStatus(CashbackRedeemRequest.Status.PENDING);
        pending.setRequestedAt(Instant.now());

        CorpDetails lockedCorp = new CorpDetails();
        lockedCorp.setCorpId("CORP0001");

        when(redeems.lockById(requestId)).thenReturn(Optional.of(pending));
        when(corps.lockById("CORP0001")).thenReturn(Optional.of(lockedCorp));
        when(payments.sumForCorporate("CORP0001", CashbackPayment.PayeeType.CORPORATE))
                .thenReturn(new BigDecimal("100.00"));
        when(redeems.sumForCorporate("CORP0001", CashbackRedeemRequest.OwnerType.CORPORATE, CashbackRedeemRequest.Status.APPROVED))
                .thenReturn(new BigDecimal("50.00"));

        AuthenticatedUser admin = new AuthenticatedUser(
                "AD0001", "9000000001", "public", "ORGANISATION_ADMIN", "Admin", null, "AD0001", null);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.approve(requestId, null, null, null, admin));
        assertEquals("There are no rewards available to request", ex.getMessage());
        verify(walletService, never()).credit(any(), any(), any(), any(), any());
    }

    @Test
    void approveCreditsBillWalletWithRewardsNoteWhenBalanceIsSufficient() {
        CashbackPaymentRepository payments = mock(CashbackPaymentRepository.class);
        CashbackRedeemRequestRepository redeems = mock(CashbackRedeemRequestRepository.class);
        BillPaymentRepository billPayments = mock(BillPaymentRepository.class);
        WalletService walletService = mock(WalletService.class);
        ClientService clients = mock(ClientService.class);
        CorpDetailsRepository corps = mock(CorpDetailsRepository.class);
        AppUserRepository users = mock(AppUserRepository.class);

        CashbackWalletService service = new CashbackWalletService(
                payments, redeems, billPayments, walletService, clients, corps, users);

        UUID requestId = UUID.randomUUID();
        CashbackRedeemRequest pending = new CashbackRedeemRequest();
        pending.setId(requestId);
        pending.setOwnerType(CashbackRedeemRequest.OwnerType.CORPORATE);
        pending.setCorporateId("CORP0001");
        pending.setRequestType(CashbackRedeemRequest.RequestType.ADD_TO_WALLET);
        pending.setAmount(new BigDecimal("40.00"));
        pending.setStatus(CashbackRedeemRequest.Status.PENDING);
        pending.setRequestedAt(Instant.now());

        CorpDetails lockedCorp = new CorpDetails();
        lockedCorp.setCorpId("CORP0001");
        Client client = new Client();
        client.setId("CORP0001");
        client.setClientName("Acme Corp");

        when(redeems.lockById(requestId)).thenReturn(Optional.of(pending));
        when(corps.lockById("CORP0001")).thenReturn(Optional.of(lockedCorp));
        when(payments.sumForCorporate("CORP0001", CashbackPayment.PayeeType.CORPORATE))
                .thenReturn(new BigDecimal("100.00"));
        when(redeems.sumForCorporate("CORP0001", CashbackRedeemRequest.OwnerType.CORPORATE, CashbackRedeemRequest.Status.APPROVED))
                .thenReturn(new BigDecimal("25.00"));
        when(payments.findByCorporateIdAndPayeeTypeOrderByBillPaidOnDesc("CORP0001", CashbackPayment.PayeeType.CORPORATE))
                .thenReturn(List.of());
        when(redeems.findByCorporateIdAndOwnerTypeOrderByRequestedAtDesc("CORP0001", CashbackRedeemRequest.OwnerType.CORPORATE))
                .thenReturn(List.of(pending));
        when(clients.getById("CORP0001")).thenReturn(client);

        AuthenticatedUser admin = new AuthenticatedUser(
                "AD0001", "9000000001", "public", "ORGANISATION_ADMIN", "Admin", null, "AD0001", null);

        service.approve(requestId, null, null, null, admin);

        verify(walletService).credit(
                eq("CORP0001"),
                eq(new BigDecimal("40.00")),
                eq(LedgerEntry.CASHBACK),
                eq("AD0001"),
                eq("Rewards added to the bill wallet"));
        assertEquals(CashbackRedeemRequest.Status.APPROVED, pending.getStatus());
    }

    @Test
    void summaryComputesDirectlyViaSqlSumsWithoutLoadingWallets() {
        CashbackPaymentRepository payments = mock(CashbackPaymentRepository.class);
        CashbackRedeemRequestRepository redeems = mock(CashbackRedeemRequestRepository.class);
        CashbackSummaryService summaryService = new CashbackSummaryService(payments, redeems);

        when(payments.sumForCorporate("CORP0001", CashbackPayment.PayeeType.CORPORATE))
                .thenReturn(new BigDecimal("250.00"));
        when(redeems.sumForCorporate("CORP0001", CashbackRedeemRequest.OwnerType.CORPORATE, CashbackRedeemRequest.Status.PENDING))
                .thenReturn(new BigDecimal("50.00"));
        when(redeems.sumForCorporate("CORP0001", CashbackRedeemRequest.OwnerType.CORPORATE, CashbackRedeemRequest.Status.APPROVED))
                .thenReturn(new BigDecimal("75.00"));

        CashbackSummaryService.Summary summary = summaryService.forCorporate("CORP0001");
        assertEquals(new BigDecimal("250.00"), summary.earned());
        assertEquals(new BigDecimal("50.00"), summary.pendingApproval());
        assertEquals(new BigDecimal("125.00"), summary.remaining());
        verify(payments, never()).findByCorporateIdAndPayeeTypeOrderByBillPaidOnDesc(any(), any());
    }

    @Test
    void corporateDeletionRemovesRewardAndVendorAssignmentRowsBeforeDeletingCorporate() {
        ClientService clientService = mock(ClientService.class);
        Client corporate = new Client();
        corporate.setId("CORP0001");
        corporate.setClientName("Acme Corp");
        corporate.setClientType(Client.ClientType.CORPORATE);
        when(clientService.getById("CORP0001")).thenReturn(corporate);

        AppUserRepository appUserRepository = mock(AppUserRepository.class);
        when(appUserRepository.findIdsByUserOrgId("CORP0001")).thenReturn(List.of());
        BranchRepository branchRepository = mock(BranchRepository.class);
        when(branchRepository.findIdsBySourceId("CORP0001")).thenReturn(List.of());
        BillRepository billRepository = mock(BillRepository.class);
        when(billRepository.findIdsBySourceId("CORP0001")).thenReturn(List.of("BILL001"));
        BillFetchRepository billFetchRepository = mock(BillFetchRepository.class);
        when(billFetchRepository.findIdsByBillIdIn(Set.of("BILL001"))).thenReturn(List.of());

        UUID paymentId = UUID.randomUUID();
        Set<UUID> paymentIds = Set.of(paymentId);
        BillPaymentRepository billPaymentRepository = mock(BillPaymentRepository.class);
        when(billPaymentRepository.findIdsByCorpId("CORP0001")).thenReturn(List.of(paymentId));
        when(billPaymentRepository.findIdsByBillIdIn(Set.of("BILL001"))).thenReturn(List.of());

        VendorAssignmentUsageRepository vendorUsageRepo = mock(VendorAssignmentUsageRepository.class);
        CashbackPaymentRepository cashbackPaymentRepo = mock(CashbackPaymentRepository.class);
        CashbackRedeemRequestRepository redeemRepo = mock(CashbackRedeemRequestRepository.class);
        CashbackLogRepository cashbackLogRepo = mock(CashbackLogRepository.class);
        CashbackRepository cashbackRepo = mock(CashbackRepository.class);
        CorpDetailsRepository corpDetailsRepo = mock(CorpDetailsRepository.class);

        CorporateDeletionService deletionService = new CorporateDeletionService(
                clientService,
                appUserRepository,
                corpDetailsRepo,
                branchRepository,
                mock(BranchMembershipRepository.class),
                vendorUsageRepo,
                cashbackRepo,
                cashbackLogRepo,
                mock(ClientCategoryConfigRepository.class),
                billRepository,
                billFetchRepository,
                billPaymentRepository,
                cashbackPaymentRepo,
                redeemRepo,
                mock(VendorPaymentRepository.class),
                mock(BillDisputeRepository.class),
                mock(BillPaymentRejectionRepository.class),
                mock(BillPaymentLogRepository.class),
                mock(LedgerEntryRepository.class),
                mock(PlatformTransactionRepository.class),
                mock(WalletTransactionRequestRepository.class),
                mock(WalletAccountRepository.class),
                mock(SupportTicketReadRepository.class),
                mock(SupportTicketMessageRepository.class),
                mock(SupportTicketRepository.class),
                mock(AuthSessionRepository.class),
                mock(DocumentRepository.class),
                mock(AuditLogRepository.class),
                mock(PasswordEncoder.class),
                mock(AuthSessionService.class),
                mock(AuditService.class),
                "super-secret");

        AuthenticatedUser superAdmin = new AuthenticatedUser(
                "SA0001", "9000000000", "public", "SUPER_ADMIN", "Super Admin", null, "SA0001", null);

        deletionService.deleteCorporateCompletely("CORP0001", "super-secret", superAdmin);

        InOrder order = inOrder(
                vendorUsageRepo,
                cashbackPaymentRepo,
                billPaymentRepository,
                redeemRepo,
                cashbackLogRepo,
                cashbackRepo,
                corpDetailsRepo);
        order.verify(vendorUsageRepo).deleteByBillPaymentIdIn(paymentIds);
        order.verify(cashbackPaymentRepo).deleteByCorporateId("CORP0001");
        order.verify(cashbackPaymentRepo).deleteByBillPaymentIdIn(paymentIds);
        order.verify(billPaymentRepository).deleteByIdIn(paymentIds);
        order.verify(redeemRepo).deleteByCorporateId("CORP0001");
        order.verify(cashbackLogRepo).deleteByCorporateId("CORP0001");
        order.verify(cashbackRepo).deleteByCorporateId("CORP0001");
        order.verify(corpDetailsRepo).deleteByCorpId("CORP0001");
    }
}
