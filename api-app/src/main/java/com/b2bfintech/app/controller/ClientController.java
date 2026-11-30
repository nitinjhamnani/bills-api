package com.b2bfintech.app.controller;

import com.b2bfintech.app.service.BranchService;
import com.b2bfintech.app.service.CorporateDeletionService;
import com.b2bfintech.app.service.VendorDailyLimitService;
import com.b2bfintech.app.service.TenantUserProvisioningService;
import com.b2bfintech.common.audit.AuditService;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.common.security.AuthenticatedUser;
import com.b2bfintech.organisation.entity.AppUser;
import com.b2bfintech.organisation.entity.Branch;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.entity.ClientOnboarding;
import com.b2bfintech.organisation.entity.UserTypes;
import com.b2bfintech.organisation.repository.AppUserRepository;
import com.b2bfintech.organisation.repository.BranchRepository;
import com.b2bfintech.organisation.service.ClientService;
import com.b2bfintech.organisation.service.OnboardingService;
import com.b2bfintech.organisation.service.TenantUserService;
import com.b2bfintech.platform.service.AuthSessionService;
import com.b2bfintech.wallet.entity.LedgerEntry;
import com.b2bfintech.wallet.service.WalletService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Organisation admin manages the lifecycle of corporates and vendors. */
@RestController
@RequestMapping("/api/v1/paytrix/clients")
public class ClientController {

    private final ClientService clientService;
    private final TenantUserProvisioningService provisioningService;
    private final TenantUserService tenantUserService;
    private final WalletService walletService;
    private final AuditService auditService;
    private final OnboardingService onboardingService;
    private final AppUserRepository appUserRepository;
    private final BranchRepository branchRepository;
    private final BranchService branchService;
    private final AuthSessionService authSessionService;
    private final CorporateDeletionService corporateDeletionService;
    private final VendorDailyLimitService dailyLimitService;

    public ClientController(
            ClientService clientService,
            TenantUserProvisioningService provisioningService,
            TenantUserService tenantUserService,
            WalletService walletService,
            AuditService auditService,
            OnboardingService onboardingService,
            AppUserRepository appUserRepository,
            BranchRepository branchRepository,
            BranchService branchService,
            AuthSessionService authSessionService,
            CorporateDeletionService corporateDeletionService,
            VendorDailyLimitService dailyLimitService) {
        this.clientService = clientService;
        this.provisioningService = provisioningService;
        this.tenantUserService = tenantUserService;
        this.walletService = walletService;
        this.auditService = auditService;
        this.onboardingService = onboardingService;
        this.appUserRepository = appUserRepository;
        this.branchRepository = branchRepository;
        this.branchService = branchService;
        this.authSessionService = authSessionService;
        this.corporateDeletionService = corporateDeletionService;
        this.dailyLimitService = dailyLimitService;
    }

    @PostMapping
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public ClientDto create(@Valid @RequestBody CreateClientRequest request,
                            @AuthenticationPrincipal AuthenticatedUser principal) {
        String onboardedBy = (principal != null && principal.userId() != null) ? "ORG_ADMIN" : null;
        String onboardedById = (principal != null) ? principal.userId() : null;
        Client client = clientService.create(
                request.clientName(),
                request.phoneNumber(),
                request.email(),
                request.clientType(),
                request.corporateKind(),
                request.contactPersonName(),
                onboardedBy,
                onboardedById);
        if (client.getClientType() == Client.ClientType.VENDOR) {
            if (request.password() != null && !request.password().isBlank()) {
                if (request.password().length() < 6 || request.password().length() > 72) {
                    throw new BadRequestException("Password must be 6 to 72 characters");
                }
                provisioningService.createClientUser(
                        request.phoneNumber(), request.clientName(), "VENDOR_ADMIN", client, request.email(), request.password());
            }
            if (request.openingBalance() != null && request.openingBalance().signum() > 0) {
                throw new BadRequestException("A vendor does not have a wallet");
            }
        } else {
            creditOpeningBalance(client, request.openingBalance(), principal == null ? null : principal.userId());
        }
        return toDto(client, 0L, null);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','MAKER','CHECKER','VIEWER')")
    public List<ClientDto> list() {
        Map<String, Long> branchCounts = new HashMap<>();
        for (BranchRepository.BranchCount row : branchRepository.countGroupedBySourceId()) {
            branchCounts.put(row.getSourceId(), row.getBranchCount());
        }
        Map<String, BigDecimal> limits = dailyLimitService.limits();
        List<Client> clients = clientService.listAll();
        Set<String> salesIds = clients.stream()
                .map(Client::getSalesUserId)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        Map<String, String> salesNames = salesIds.isEmpty()
                ? Map.of()
                : appUserRepository.findAllById(salesIds).stream()
                        .collect(java.util.stream.Collectors.toMap(
                                AppUser::getUserId, AppUser::getName, (left, right) -> left));
        return clients.stream()
                .map(client -> ClientDto.from(
                        client,
                        ClientOnboarding.from(client),
                        client.getSalesUserId() == null ? null : salesNames.get(client.getSalesUserId()),
                        branchCounts.getOrDefault(client.getId(), 0L),
                        capOnly(client, limits)))
                .toList();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','MAKER','CHECKER','VIEWER')")
    public ClientDto get(@PathVariable String id) {
        Client client = clientService.getById(id);
        return toDto(client, dailyLimit(client));
    }

    @PatchMapping("/{id}/daily-limit")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    public ClientDto setDailyLimit(@PathVariable String id, @Valid @RequestBody DailyLimitRequest request) {
        dailyLimitService.setLimit(id, request.amount());
        Client client = clientService.getById(id);
        return toDto(client, dailyLimit(client));
    }

    @PatchMapping("/{id}/sales-person")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    public ClientDto assignSalesPerson(@PathVariable String id, @RequestBody SalesPersonRequest request) {
        return toDto(clientService.assignSalesPerson(id, parseSalesUserId(request.salesUserId())));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    public ClientDto updateDetails(@PathVariable String id, @Valid @RequestBody UpdateClientDetailsRequest request) {
        return toDto(clientService.updateDetails(
                id,
                request.clientName(),
                request.corporateKind(),
                request.contactPersonName(),
                request.contactEmail(),
                request.contactPhone()));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    @Transactional
    public ClientDto setStatus(@PathVariable String id, @RequestBody StatusRequest request) {
        Client.ClientStatus status = Client.ClientStatus.valueOf(request.status());
        if (status == Client.ClientStatus.ACTIVE) {
            onboardingService.assertCanActivate(id);
        }
        Client updated = clientService.setStatus(id, status);
        if (status == Client.ClientStatus.SUSPENDED || status == Client.ClientStatus.TERMINATED) {
            authSessionService.revokeAllForClient(id, "CLIENT_" + status.name());
        }
        return toDto(updated);
    }

    @PostMapping("/{id}/delete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public void deleteCorporate(
            @PathVariable String id,
            @Valid @RequestBody DeleteCorporateRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        corporateDeletionService.deleteCorporateCompletely(id, request.password(), principal);
    }

    public record DeleteCorporateRequest(@NotBlank String password) {
    }

    @PostMapping("/{id}/users")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public ClientUserDto addUser(@PathVariable String id, @Valid @RequestBody AddClientUserRequest request) {
        Client client = clientService.getById(id);
        Set<String> allowedRoles = client.getClientType() == Client.ClientType.VENDOR
                ? UserTypes.VENDOR_ASSIGNABLE_ROLES
                : UserTypes.CORPORATE_ASSIGNABLE_ROLES;
        if (!allowedRoles.contains(request.role())) {
            throw new BadRequestException("role must be one of " + allowedRoles);
        }
        if (client.getStatus() != Client.ClientStatus.ACTIVE) {
            throw new BadRequestException(client.getClientType() == Client.ClientType.VENDOR
                    ? "Mark the vendor as active before creating users"
                    : "Mark the corporate as active before creating users");
        }
        String rawEmail = (request.email() == null || request.email().isBlank()) ? null : request.email().trim();
        var provisioned = provisioningService.createClientUserWithBranches(
                request.phoneNumber(), request.fullName(), request.role(), client, rawEmail, request.password(),
                request.branchId());
        return ClientUserDto.from(provisioned.user(), provisioned.screenRole(), provisioned.branches());
    }

    @GetMapping("/{id}/users")
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','MAKER','CHECKER','VIEWER')")
    public List<ClientUserDto> listUsers(@PathVariable String id) {
        Client client = clientService.getById(id);
        boolean corporate = client.getClientType() == Client.ClientType.CORPORATE;
        List<AppUser> users = tenantUserService.listForClient(id);
        Map<String, List<Branch>> branchesByUser = corporate
                ? branchService.branchesByUser(id, users.stream().map(AppUser::getUserId).toList())
                : Map.of();
        return users.stream()
                .map(user -> {
                    List<Branch> assigned = branchesByUser.getOrDefault(user.getUserId(), List.of());
                    return ClientUserDto.from(
                            user,
                            branchService.screenRole(user, !assigned.isEmpty()),
                            assigned);
                })
                .toList();
    }

    @PutMapping("/{id}/users/{userId}/branches")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    public ClientUserDto updateUserBranches(
            @PathVariable String id,
            @PathVariable String userId,
            @RequestBody UpdateUserBranchesRequest request) {
        AppUser user = requireClientUser(id, userId);
        List<Branch> assigned = branchService.setBranchesForUser(id, userId, request.resolvedBranchIds());
        return ClientUserDto.from(user, branchService.screenRole(user), assigned);
    }

    @PatchMapping("/{id}/users/{userId}/suspend")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    public void suspendUser(@PathVariable String id, @PathVariable String userId) {
        AppUser target = requireClientUser(id, userId);
        if (isLastActiveAdmin(id, target)) {
            throw new BadRequestException("Cannot suspend the last active admin");
        }
        provisioningService.suspendUser(userId);
    }

    @PatchMapping("/{id}/users/{userId}/reactivate")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    public void reactivateUser(@PathVariable String id, @PathVariable String userId) {
        requireClientUser(id, userId);
        provisioningService.reactivateUser(userId);
    }

    private AppUser requireClientUser(String clientId, String userId) {
        AppUser user = tenantUserService.getById(userId);
        if (user.organisationId() == null || !clientId.equals(user.organisationId())) {
            throw new ResourceNotFoundException("User not found");
        }
        return user;
    }

    private boolean isLastActiveAdmin(String clientId, AppUser target) {
        boolean isAdmin = target.hasUserType(AppUser.UserType.CORP_ADMIN)
                || target.hasUserType(AppUser.UserType.VENDOR_ADMIN);
        if (!isAdmin) {
            return false;
        }
        return tenantUserService.listForClient(clientId).stream()
                .filter(user -> user.hasUserType(AppUser.UserType.CORP_ADMIN)
                        || user.hasUserType(AppUser.UserType.VENDOR_ADMIN))
                .filter(user -> user.getStatus() == AppUser.UserStatus.ACTIVE)
                .count() <= 1;
    }

    public record AddClientUserRequest(
            @NotBlank @Pattern(regexp = "\\d{10}") String phoneNumber,
            @NotBlank String fullName,
            @NotBlank String role,
            String email,
            @NotBlank @Size(min = 6, max = 72) String password,
            String branchId) {
    }

    public record UpdateUserBranchesRequest(String branchId, List<String> branchIds) {
        public List<String> resolvedBranchIds() {
            if (branchIds != null) {
                return branchIds;
            }
            if (branchId != null && !branchId.isBlank()) {
                return List.of(branchId.trim());
            }
            return List.of();
        }
    }

    public record UserBranchDto(String id, String name, String code) {
        static UserBranchDto from(Branch b) {
            return new UserBranchDto(b.getId(), b.getName(), b.getCode());
        }
    }

    public record ClientUserDto(
            String id,
            String phoneNumber,
            String email,
            String userCode,
            String fullName,
            String role,
            String status,
            List<UserBranchDto> branches) {
        static ClientUserDto from(AppUser u) {
            return from(u, u.getRole() == null ? null : u.getRole().getName(), List.of());
        }

        static ClientUserDto from(AppUser u, String role) {
            return from(u, role, List.of());
        }

        static ClientUserDto from(AppUser u, String role, List<Branch> branches) {
            return new ClientUserDto(
                    u.getId(),
                    u.getPhoneNumber(),
                    u.getEmail(),
                    u.getUserCode(),
                    u.getFullName(),
                    role,
                    u.getStatus().name(),
                    branches == null ? List.of() : branches.stream().map(UserBranchDto::from).toList());
        }
    }

    public record CreateClientRequest(
            @NotBlank String clientName,
            String contactPersonName,
            @NotBlank @Pattern(regexp = "\\d{10}") String phoneNumber,
            @Email String email,
            String password,
            @NotNull Client.ClientType clientType,
            Client.CorporateKind corporateKind,
            @DecimalMin(value = "0.00", inclusive = true) @Digits(integer = 12, fraction = 2) BigDecimal openingBalance) {
    }

    private void creditOpeningBalance(Client client, BigDecimal openingBalance, String userId) {
        if (openingBalance == null || openingBalance.signum() <= 0) {
            return;
        }
        walletService.credit(client.getId(), openingBalance, LedgerEntry.RECHARGE, userId);
        auditService.record("WALLET_OPENING_CREDIT", "Client", client.getId(),
                "credited opening balance " + openingBalance);
    }

    public record StatusRequest(@NotBlank String status) {
    }

    public record SalesPersonRequest(String salesUserId) {
    }

    public record UpdateClientDetailsRequest(
            @NotBlank String clientName,
            Client.CorporateKind corporateKind,
            String contactPersonName,
            String contactEmail,
            String contactPhone) {
    }

    public record DailyLimitRequest(
            @DecimalMin("0") @Digits(integer = 12, fraction = 2) BigDecimal amount) {
    }

    public record ClientDto(
            String id, String clientName, String clientCode, String contactPhone, String contactEmail, String contactPersonName, String clientType,
            String corporateKind, String status,
            Instant createdAt, String kycStatus, String contractStatus, boolean detailsSubmitted,
            String salesUserId, String salesPersonName, long branchCount,
            BigDecimal dailyAssignmentLimit, BigDecimal dailyAssignedAmount, BigDecimal dailyRemaining) {
        static ClientDto from(Client a, ClientOnboarding onboarding, String salesPersonName, long branchCount,
                              VendorDailyLimitService.Snapshot limit) {
            VendorDailyLimitService.Snapshot figures = limit == null
                    ? VendorDailyLimitService.Snapshot.none() : limit;
            return new ClientDto(a.getId(), a.getClientName(), a.getClientCode(), a.getContactPhone(),
                    a.getEmail(),
                    a.getSigningAuthority(),
                    a.getClientType().name(),
                    a.getCorporateKind() == null ? null : a.getCorporateKind().name(),
                    a.getStatus().name(), a.getCreatedAt(),
                    onboarding.getKycStatus().name(), onboarding.getContractStatus().name(),
                    onboarding.isDetailsSubmitted(),
                    a.getSalesUserId(),
                    salesPersonName, branchCount,
                    figures.limit(), figures.usedToday(), figures.remaining());
        }
    }

    private ClientDto toDto(Client client) {
        long branchCount = client.getClientType() == Client.ClientType.CORPORATE
                ? branchRepository.countBySourceId(client.getId())
                : 0L;
        return toDto(client, branchCount, null);
    }

    private ClientDto toDto(Client client, VendorDailyLimitService.Snapshot limit) {
        long branchCount = client.getClientType() == Client.ClientType.CORPORATE
                ? branchRepository.countBySourceId(client.getId())
                : 0L;
        return toDto(client, branchCount, limit);
    }

    private ClientDto toDto(Client client, long branchCount) {
        return toDto(client, branchCount, null);
    }

    private ClientDto toDto(Client client, long branchCount, VendorDailyLimitService.Snapshot limit) {
        String salesPersonName = null;
        if (client.getSalesUserId() != null) {
            salesPersonName = appUserRepository.findById(client.getSalesUserId())
                    .map(AppUser::getName)
                    .orElse(null);
        }
        return ClientDto.from(client, ClientOnboarding.from(client), salesPersonName, branchCount, limit);
    }

    private VendorDailyLimitService.Snapshot capOnly(Client client, Map<String, BigDecimal> limits) {
        if (client.getClientType() != Client.ClientType.VENDOR || !limits.containsKey(client.getId())) {
            return VendorDailyLimitService.Snapshot.none();
        }
        return new VendorDailyLimitService.Snapshot(limits.get(client.getId()), null, null);
    }

    private VendorDailyLimitService.Snapshot dailyLimit(Client client) {
        if (client.getClientType() != Client.ClientType.VENDOR) {
            return VendorDailyLimitService.Snapshot.none();
        }
        return dailyLimitService.snapshot(client.getId());
    }

    private static String parseSalesUserId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String code = raw.trim().toUpperCase();
        if (!code.matches("[A-Z0-9]{6}")) {
            throw new BadRequestException("Choose an active sales person");
        }
        return code;
    }
}
