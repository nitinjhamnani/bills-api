package com.b2bfintech.app.service;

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
import com.b2bfintech.wallet.repository.LedgerEntryRepository;
import com.b2bfintech.wallet.repository.PlatformTransactionRepository;
import com.b2bfintech.wallet.repository.WalletAccountRepository;
import com.b2bfintech.wallet.repository.WalletTransactionRequestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CorporateDeletionServiceTest {

    private ClientService clientService;
    private AppUserRepository appUserRepository;
    private CorpDetailsRepository corpDetailsRepository;
    private BranchRepository branchRepository;
    private BranchMembershipRepository branchMembershipRepository;
    private VendorAssignmentUsageRepository vendorAssignmentUsageRepository;
    private CashbackRepository cashbackRepository;
    private CashbackLogRepository cashbackLogRepository;
    private ClientCategoryConfigRepository clientCategoryConfigRepository;
    private BillRepository billRepository;
    private BillFetchRepository billFetchRepository;
    private BillPaymentRepository billPaymentRepository;
    private CashbackPaymentRepository cashbackPaymentRepository;
    private CashbackRedeemRequestRepository cashbackRedeemRequestRepository;
    private VendorPaymentRepository vendorPaymentRepository;
    private BillDisputeRepository billDisputeRepository;
    private BillPaymentRejectionRepository billPaymentRejectionRepository;
    private BillPaymentLogRepository billPaymentLogRepository;
    private LedgerEntryRepository ledgerEntryRepository;
    private PlatformTransactionRepository platformTransactionRepository;
    private WalletTransactionRequestRepository walletTransactionRequestRepository;
    private WalletAccountRepository walletAccountRepository;
    private SupportTicketReadRepository supportTicketReadRepository;
    private SupportTicketMessageRepository supportTicketMessageRepository;
    private SupportTicketRepository supportTicketRepository;
    private AuthSessionRepository authSessionRepository;
    private DocumentRepository documentRepository;
    private AuditLogRepository auditLogRepository;
    private PasswordEncoder passwordEncoder;
    private AuthSessionService authSessionService;
    private AuditService auditService;
    private CorporateDeletionService service;

    private final AuthenticatedUser superAdmin = new AuthenticatedUser(
            "SA0001", "9000000000", "public", "SUPER_ADMIN", "Super Admin", null, "SA0001", null);

    @BeforeEach
    void setUp() {
        clientService = mock(ClientService.class);
        appUserRepository = mock(AppUserRepository.class);
        corpDetailsRepository = mock(CorpDetailsRepository.class);
        branchRepository = mock(BranchRepository.class);
        branchMembershipRepository = mock(BranchMembershipRepository.class);
        vendorAssignmentUsageRepository = mock(VendorAssignmentUsageRepository.class);
        cashbackRepository = mock(CashbackRepository.class);
        cashbackLogRepository = mock(CashbackLogRepository.class);
        clientCategoryConfigRepository = mock(ClientCategoryConfigRepository.class);
        billRepository = mock(BillRepository.class);
        billFetchRepository = mock(BillFetchRepository.class);
        billPaymentRepository = mock(BillPaymentRepository.class);
        cashbackPaymentRepository = mock(CashbackPaymentRepository.class);
        cashbackRedeemRequestRepository = mock(CashbackRedeemRequestRepository.class);
        vendorPaymentRepository = mock(VendorPaymentRepository.class);
        billDisputeRepository = mock(BillDisputeRepository.class);
        billPaymentRejectionRepository = mock(BillPaymentRejectionRepository.class);
        billPaymentLogRepository = mock(BillPaymentLogRepository.class);
        ledgerEntryRepository = mock(LedgerEntryRepository.class);
        platformTransactionRepository = mock(PlatformTransactionRepository.class);
        walletTransactionRequestRepository = mock(WalletTransactionRequestRepository.class);
        walletAccountRepository = mock(WalletAccountRepository.class);
        supportTicketReadRepository = mock(SupportTicketReadRepository.class);
        supportTicketMessageRepository = mock(SupportTicketMessageRepository.class);
        supportTicketRepository = mock(SupportTicketRepository.class);
        authSessionRepository = mock(AuthSessionRepository.class);
        documentRepository = mock(DocumentRepository.class);
        auditLogRepository = mock(AuditLogRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        authSessionService = mock(AuthSessionService.class);
        auditService = mock(AuditService.class);

        service = new CorporateDeletionService(
                clientService,
                appUserRepository,
                corpDetailsRepository,
                branchRepository,
                branchMembershipRepository,
                vendorAssignmentUsageRepository,
                cashbackRepository,
                cashbackLogRepository,
                clientCategoryConfigRepository,
                billRepository,
                billFetchRepository,
                billPaymentRepository,
                cashbackPaymentRepository,
                cashbackRedeemRequestRepository,
                vendorPaymentRepository,
                billDisputeRepository,
                billPaymentRejectionRepository,
                billPaymentLogRepository,
                ledgerEntryRepository,
                platformTransactionRepository,
                walletTransactionRequestRepository,
                walletAccountRepository,
                supportTicketReadRepository,
                supportTicketMessageRepository,
                supportTicketRepository,
                authSessionRepository,
                documentRepository,
                auditLogRepository,
                passwordEncoder,
                authSessionService,
                auditService,
                "super-secret");
    }

    @Test
    void deletesAllCorporateDataInStrictForeignKeyTopologicalOrderViaPureJpa() {
        Client corporate = new Client();
        corporate.setId("COABC123");
        corporate.setClientName("Acme Corp");
        corporate.setClientType(Client.ClientType.CORPORATE);
        when(clientService.getById("COABC123")).thenReturn(corporate);

        when(appUserRepository.findIdsByUserOrgId("COABC123")).thenReturn(List.of("USR001"));
        when(branchRepository.findIdsBySourceId("COABC123")).thenReturn(List.of("BR000001"));
        when(billRepository.findIdsBySourceId("COABC123")).thenReturn(List.of("BILL000001"));
        when(billRepository.findIdsByBranchIdIn(List.of("BR000001"))).thenReturn(List.of());
        when(billRepository.findIdsByUserIdIn(List.of("USR001"))).thenReturn(List.of());

        UUID fetchId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        Set<String> expectedBills = Set.of("BILL000001");
        Set<UUID> expectedFetches = Set.of(fetchId);
        Set<UUID> expectedPayments = Set.of(paymentId);

        when(billFetchRepository.findIdsByBillIdIn(expectedBills)).thenReturn(List.of(fetchId));
        when(billPaymentRepository.findIdsByCorpId("COABC123")).thenReturn(List.of(paymentId));
        when(billPaymentRepository.findIdsByBillIdIn(expectedBills)).thenReturn(List.of());
        when(billPaymentRepository.findIdsByBillFetchIdIn(expectedFetches)).thenReturn(List.of());

        service.deleteCorporateCompletely("COABC123", "super-secret", superAdmin);

        InOrder order = inOrder(
                authSessionService,
                vendorAssignmentUsageRepository,
                cashbackPaymentRepository,
                vendorPaymentRepository,
                billDisputeRepository,
                billPaymentRejectionRepository,
                billPaymentLogRepository,
                billPaymentRepository,
                billRepository,
                billFetchRepository,
                ledgerEntryRepository,
                platformTransactionRepository,
                walletTransactionRequestRepository,
                walletAccountRepository,
                supportTicketReadRepository,
                supportTicketMessageRepository,
                supportTicketRepository,
                branchMembershipRepository,
                branchRepository,
                cashbackRedeemRequestRepository,
                cashbackLogRepository,
                cashbackRepository,
                clientCategoryConfigRepository,
                documentRepository,
                authSessionRepository,
                auditLogRepository,
                appUserRepository,
                corpDetailsRepository,
                auditService);

        order.verify(authSessionService).revokeAllForClient("COABC123", "CORPORATE_DELETED");
        order.verify(authSessionService).revokeAllForUser("USR001", "CORPORATE_DELETED");
        order.verify(vendorAssignmentUsageRepository).deleteByBillPaymentIdIn(expectedPayments);
        order.verify(cashbackPaymentRepository).deleteByCorporateId("COABC123");
        order.verify(cashbackPaymentRepository).deleteByBillPaymentIdIn(expectedPayments);
        order.verify(vendorPaymentRepository).deleteByBillPaymentIdIn(expectedPayments);
        order.verify(billDisputeRepository).deleteByBillPaymentIdIn(expectedPayments);
        order.verify(billPaymentRejectionRepository).deleteByBillPaymentIdIn(expectedPayments);
        order.verify(billPaymentLogRepository).deleteByBillIdIn(expectedBills);
        order.verify(billPaymentLogRepository).deleteByBillPaymentIdIn(expectedPayments);
        order.verify(billPaymentRepository).deleteByIdIn(expectedPayments);
        order.verify(billRepository).clearLatestFetchByBillIdIn(expectedBills);
        order.verify(billFetchRepository).deleteByBillIdIn(expectedBills);
        order.verify(billRepository).deleteByBillIdIn(expectedBills);
        order.verify(ledgerEntryRepository).deleteByWalletOwnerId("COABC123");
        order.verify(platformTransactionRepository).deleteByWalletOwnerId("COABC123");
        order.verify(walletTransactionRequestRepository).deleteByCorpId("COABC123");
        order.verify(walletAccountRepository).deleteByWalletUserId("COABC123");
        order.verify(supportTicketReadRepository).deleteByTicketClientId("COABC123");
        order.verify(supportTicketReadRepository).deleteByUserIdIn(List.of("USR001"));
        order.verify(supportTicketMessageRepository).deleteByTicketClientId("COABC123");
        order.verify(supportTicketMessageRepository).deleteByAuthorUserIdIn(List.of("USR001"));
        order.verify(supportTicketRepository).deleteByClientId("COABC123");
        order.verify(branchMembershipRepository).deleteByCorporateBranches("COABC123");
        order.verify(branchMembershipRepository).deleteByUserIdIn(List.of("USR001"));
        order.verify(branchRepository).deleteBySourceId("COABC123");
        order.verify(cashbackRedeemRequestRepository).deleteByCorporateId("COABC123");
        order.verify(cashbackLogRepository).deleteByCorporateId("COABC123");
        order.verify(cashbackRepository).deleteByCorporateId("COABC123");
        order.verify(clientCategoryConfigRepository).deleteByClientId("COABC123");
        order.verify(documentRepository).deleteByOwnerId("COABC123");
        order.verify(authSessionRepository).deleteByClientId("COABC123");
        order.verify(authSessionRepository).deleteByUserIdIn(List.of("USR001"));
        order.verify(auditLogRepository).deleteByClientEntity("COABC123");
        order.verify(auditLogRepository).deleteByActorUserIdIn(List.of("USR001"));
        order.verify(appUserRepository).deleteByUserOrgId("COABC123");
        order.verify(corpDetailsRepository).deleteByCorpId("COABC123");
        order.verify(auditService).record(eq("CORPORATE_DELETED"), eq("Client"), eq("COABC123"), any());
    }

    @Test
    void skipsEmptyInClauseQueriesWhenCorporateHasZeroUsersBranchesOrBills() {
        Client corporate = new Client();
        corporate.setId("COEMPTY1");
        corporate.setClientName("Empty Corp");
        corporate.setClientType(Client.ClientType.CORPORATE);
        when(clientService.getById("COEMPTY1")).thenReturn(corporate);

        when(appUserRepository.findIdsByUserOrgId("COEMPTY1")).thenReturn(List.of());
        when(branchRepository.findIdsBySourceId("COEMPTY1")).thenReturn(List.of());
        when(billRepository.findIdsBySourceId("COEMPTY1")).thenReturn(List.of());
        when(billPaymentRepository.findIdsByCorpId("COEMPTY1")).thenReturn(List.of());

        service.deleteCorporateCompletely("COEMPTY1", "super-secret", superAdmin);

        verify(billRepository, never()).findIdsByBranchIdIn(any());
        verify(billRepository, never()).findIdsByUserIdIn(any());
        verify(billFetchRepository, never()).findIdsByBillIdIn(any());
        verify(billPaymentRepository, never()).findIdsByBillIdIn(any());
        verify(billPaymentRepository, never()).findIdsByBillFetchIdIn(any());
        verify(vendorAssignmentUsageRepository, never()).deleteByBillPaymentIdIn(any());
        verify(billPaymentRepository, never()).deleteByIdIn(any());
        verify(billRepository, never()).clearLatestFetchByBillIdIn(any());
        verify(billFetchRepository, never()).deleteByBillIdIn(any());
        verify(billRepository, never()).deleteByBillIdIn(any());
        verify(supportTicketReadRepository, never()).deleteByUserIdIn(any());
        verify(supportTicketMessageRepository, never()).deleteByAuthorUserIdIn(any());
        verify(branchMembershipRepository, never()).deleteByUserIdIn(any());
        verify(authSessionRepository, never()).deleteByUserIdIn(any());
        verify(auditLogRepository, never()).deleteByActorUserIdIn(any());

        verify(corpDetailsRepository).deleteByCorpId("COEMPTY1");
        verify(auditService).record(eq("CORPORATE_DELETED"), eq("Client"), eq("COEMPTY1"), any());
    }

    @Test
    void rejectsNonSuperAdminOrVendorDeletion() {
        AuthenticatedUser orgAdmin = new AuthenticatedUser(
                "AD0001", "9000000001", "public", "ORGANISATION_ADMIN", "Admin", null, "AD0001", null);
        assertThrows(AccessDeniedException.class,
                () -> service.deleteCorporateCompletely("COABC123", "super-secret", orgAdmin));

        Client vendor = new Client();
        vendor.setId("VDABC123");
        vendor.setClientType(Client.ClientType.VENDOR);
        when(clientService.getById("VDABC123")).thenReturn(vendor);

        assertThrows(BadRequestException.class,
                () -> service.deleteCorporateCompletely("VDABC123", "super-secret", superAdmin));
        verify(corpDetailsRepository, never()).deleteByCorpId(any());
    }
}
