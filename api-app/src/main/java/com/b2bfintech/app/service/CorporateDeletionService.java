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
import com.b2bfintech.organisation.entity.AppUser;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Permanently deletes a corporate organisation, all of its users, sessions, branches,
 * bills, bill fetches, bill payments, disputes, wallet ledger entries, support tickets,
 * documents, and category configurations via FK-ordered Spring Data JPA bulk JPQL deletes
 * after verifying the Super Admin password.
 */
@Service
public class CorporateDeletionService {

    private final ClientService clientService;
    private final AppUserRepository appUserRepository;
    private final CorpDetailsRepository corpDetailsRepository;
    private final BranchRepository branchRepository;
    private final BranchMembershipRepository branchMembershipRepository;
    private final VendorAssignmentUsageRepository vendorAssignmentUsageRepository;
    private final CashbackRepository cashbackRepository;
    private final CashbackLogRepository cashbackLogRepository;
    private final ClientCategoryConfigRepository clientCategoryConfigRepository;
    private final BillRepository billRepository;
    private final BillFetchRepository billFetchRepository;
    private final BillPaymentRepository billPaymentRepository;
    private final CashbackPaymentRepository cashbackPaymentRepository;
    private final CashbackRedeemRequestRepository cashbackRedeemRequestRepository;
    private final VendorPaymentRepository vendorPaymentRepository;
    private final BillDisputeRepository billDisputeRepository;
    private final BillPaymentRejectionRepository billPaymentRejectionRepository;
    private final BillPaymentLogRepository billPaymentLogRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final PlatformTransactionRepository platformTransactionRepository;
    private final WalletTransactionRequestRepository walletTransactionRequestRepository;
    private final WalletAccountRepository walletAccountRepository;
    private final SupportTicketReadRepository supportTicketReadRepository;
    private final SupportTicketMessageRepository supportTicketMessageRepository;
    private final SupportTicketRepository supportTicketRepository;
    private final AuthSessionRepository authSessionRepository;
    private final DocumentRepository documentRepository;
    private final AuditLogRepository auditLogRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthSessionService authSessionService;
    private final AuditService auditService;
    private final String configuredSuperAdminPassword;

    public CorporateDeletionService(
            ClientService clientService,
            AppUserRepository appUserRepository,
            CorpDetailsRepository corpDetailsRepository,
            BranchRepository branchRepository,
            BranchMembershipRepository branchMembershipRepository,
            VendorAssignmentUsageRepository vendorAssignmentUsageRepository,
            CashbackRepository cashbackRepository,
            CashbackLogRepository cashbackLogRepository,
            ClientCategoryConfigRepository clientCategoryConfigRepository,
            BillRepository billRepository,
            BillFetchRepository billFetchRepository,
            BillPaymentRepository billPaymentRepository,
            CashbackPaymentRepository cashbackPaymentRepository,
            CashbackRedeemRequestRepository cashbackRedeemRequestRepository,
            VendorPaymentRepository vendorPaymentRepository,
            BillDisputeRepository billDisputeRepository,
            BillPaymentRejectionRepository billPaymentRejectionRepository,
            BillPaymentLogRepository billPaymentLogRepository,
            LedgerEntryRepository ledgerEntryRepository,
            PlatformTransactionRepository platformTransactionRepository,
            WalletTransactionRequestRepository walletTransactionRequestRepository,
            WalletAccountRepository walletAccountRepository,
            SupportTicketReadRepository supportTicketReadRepository,
            SupportTicketMessageRepository supportTicketMessageRepository,
            SupportTicketRepository supportTicketRepository,
            AuthSessionRepository authSessionRepository,
            DocumentRepository documentRepository,
            AuditLogRepository auditLogRepository,
            PasswordEncoder passwordEncoder,
            AuthSessionService authSessionService,
            AuditService auditService,
            @Value("${app.auth.platform-admin-password:}") String configuredSuperAdminPassword) {
        this.clientService = clientService;
        this.appUserRepository = appUserRepository;
        this.corpDetailsRepository = corpDetailsRepository;
        this.branchRepository = branchRepository;
        this.branchMembershipRepository = branchMembershipRepository;
        this.vendorAssignmentUsageRepository = vendorAssignmentUsageRepository;
        this.cashbackRepository = cashbackRepository;
        this.cashbackLogRepository = cashbackLogRepository;
        this.clientCategoryConfigRepository = clientCategoryConfigRepository;
        this.billRepository = billRepository;
        this.billFetchRepository = billFetchRepository;
        this.billPaymentRepository = billPaymentRepository;
        this.cashbackPaymentRepository = cashbackPaymentRepository;
        this.cashbackRedeemRequestRepository = cashbackRedeemRequestRepository;
        this.vendorPaymentRepository = vendorPaymentRepository;
        this.billDisputeRepository = billDisputeRepository;
        this.billPaymentRejectionRepository = billPaymentRejectionRepository;
        this.billPaymentLogRepository = billPaymentLogRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.platformTransactionRepository = platformTransactionRepository;
        this.walletTransactionRequestRepository = walletTransactionRequestRepository;
        this.walletAccountRepository = walletAccountRepository;
        this.supportTicketReadRepository = supportTicketReadRepository;
        this.supportTicketMessageRepository = supportTicketMessageRepository;
        this.supportTicketRepository = supportTicketRepository;
        this.authSessionRepository = authSessionRepository;
        this.documentRepository = documentRepository;
        this.auditLogRepository = auditLogRepository;
        this.passwordEncoder = passwordEncoder;
        this.authSessionService = authSessionService;
        this.auditService = auditService;
        this.configuredSuperAdminPassword = configuredSuperAdminPassword;
    }

    @Transactional
    public void deleteCorporateCompletely(String corpId, String rawPassword, AuthenticatedUser principal) {
        if (principal == null || !"SUPER_ADMIN".equals(principal.role())) {
            throw new AccessDeniedException("Only Super Admin can delete a corporate");
        }
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new BadRequestException("Enter the Super Admin password to confirm deletion");
        }
        verifySuperAdminPassword(rawPassword, principal);

        Client client = clientService.getById(corpId);
        if (client.getClientType() != Client.ClientType.CORPORATE) {
            throw new BadRequestException("Only a corporate account can be deleted");
        }
        String corpName = client.getClientName();

        List<String> userIds = appUserRepository.findIdsByUserOrgId(corpId);
        List<String> branchIds = branchRepository.findIdsBySourceId(corpId);

        authSessionService.revokeAllForClient(corpId, "CORPORATE_DELETED");
        for (String userId : userIds) {
            authSessionService.revokeAllForUser(userId, "CORPORATE_DELETED");
        }

        Set<String> billIds = new LinkedHashSet<>(billRepository.findIdsBySourceId(corpId));
        if (!branchIds.isEmpty()) {
            billIds.addAll(billRepository.findIdsByBranchIdIn(branchIds));
        }
        if (!userIds.isEmpty()) {
            billIds.addAll(billRepository.findIdsByUserIdIn(userIds));
        }

        Set<UUID> fetchIds = billIds.isEmpty()
                ? Set.of()
                : new LinkedHashSet<>(billFetchRepository.findIdsByBillIdIn(billIds));

        Set<UUID> paymentIds = new LinkedHashSet<>(billPaymentRepository.findIdsByCorpId(corpId));
        if (!billIds.isEmpty()) {
            paymentIds.addAll(billPaymentRepository.findIdsByBillIdIn(billIds));
        }
        if (!fetchIds.isEmpty()) {
            paymentIds.addAll(billPaymentRepository.findIdsByBillFetchIdIn(fetchIds));
        }

        // 1. Delete children of bill_payment and bills in strict FK order
        if (!paymentIds.isEmpty()) {
            vendorAssignmentUsageRepository.deleteByBillPaymentIdIn(paymentIds);
        }
        cashbackPaymentRepository.deleteByCorporateId(corpId);
        if (!paymentIds.isEmpty()) {
            cashbackPaymentRepository.deleteByBillPaymentIdIn(paymentIds);
            vendorPaymentRepository.deleteByBillPaymentIdIn(paymentIds);
            billDisputeRepository.deleteByBillPaymentIdIn(paymentIds);
            billPaymentRejectionRepository.deleteByBillPaymentIdIn(paymentIds);
        }
        if (!billIds.isEmpty()) {
            billPaymentLogRepository.deleteByBillIdIn(billIds);
        }
        if (!paymentIds.isEmpty()) {
            billPaymentLogRepository.deleteByBillPaymentIdIn(paymentIds);
            billPaymentRepository.deleteByIdIn(paymentIds);
        }
        if (!billIds.isEmpty()) {
            billRepository.clearLatestFetchByBillIdIn(billIds);
            billFetchRepository.deleteByBillIdIn(billIds);
            billRepository.deleteByBillIdIn(billIds);
        }

        // 2. Delete wallet, ledger entries, platform transactions, and top-up requests
        ledgerEntryRepository.deleteByWalletOwnerId(corpId);
        platformTransactionRepository.deleteByWalletOwnerId(corpId);
        walletTransactionRequestRepository.deleteByCorpId(corpId);
        walletAccountRepository.deleteByWalletUserId(corpId);

        // 3. Delete support tickets, messages, and read receipts
        supportTicketReadRepository.deleteByTicketClientId(corpId);
        if (!userIds.isEmpty()) {
            supportTicketReadRepository.deleteByUserIdIn(userIds);
        }
        supportTicketMessageRepository.deleteByTicketClientId(corpId);
        if (!userIds.isEmpty()) {
            supportTicketMessageRepository.deleteByAuthorUserIdIn(userIds);
        }
        supportTicketRepository.deleteByClientId(corpId);

        // 4. Delete branch memberships and branches
        branchMembershipRepository.deleteByCorporateBranches(corpId);
        if (!userIds.isEmpty()) {
            branchMembershipRepository.deleteByUserIdIn(userIds);
        }
        branchRepository.deleteBySourceId(corpId);

        // 5. Delete reward rules, logs, redeem requests, category configs, documents, sessions, and audit logs
        cashbackRedeemRequestRepository.deleteByCorporateId(corpId);
        cashbackLogRepository.deleteByCorporateId(corpId);
        cashbackRepository.deleteByCorporateId(corpId);
        clientCategoryConfigRepository.deleteByClientId(corpId);
        documentRepository.deleteByOwnerId(corpId);
        authSessionRepository.deleteByClientId(corpId);
        if (!userIds.isEmpty()) {
            authSessionRepository.deleteByUserIdIn(userIds);
        }
        auditLogRepository.deleteByClientEntity(corpId);
        if (!userIds.isEmpty()) {
            auditLogRepository.deleteByActorUserIdIn(userIds);
        }

        // 6. Delete corporate users and corporate row
        appUserRepository.deleteByUserOrgId(corpId);
        corpDetailsRepository.deleteByCorpId(corpId);

        auditService.record(
                "CORPORATE_DELETED",
                "Client",
                corpId,
                "Permanently deleted corporate " + corpName + " (" + corpId + ") and all related users and data");
    }

    private void verifySuperAdminPassword(String rawPassword, AuthenticatedUser principal) {
        boolean matchesProperty = configuredSuperAdminPassword != null
                && !configuredSuperAdminPassword.isBlank()
                && configuredSuperAdminPassword.equals(rawPassword);
        if (matchesProperty) {
            return;
        }
        boolean matchesStoredUser = principal.userId() != null
                && appUserRepository.findById(principal.userId())
                        .filter(AppUser::isSuperAdmin)
                        .map(user -> user.getPassword() != null
                                && !user.getPassword().isBlank()
                                && passwordEncoder.matches(rawPassword, user.getPassword()))
                        .orElse(false);
        if (!matchesStoredUser) {
            throw new BadRequestException("Incorrect Super Admin password");
        }
    }
}
