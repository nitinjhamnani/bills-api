package com.b2bfintech.app.controller;

import com.b2bfintech.app.controller.ClientController.AddClientUserRequest;
import com.b2bfintech.app.controller.ClientController.ClientUserDto;
import com.b2bfintech.app.controller.ClientController.UpdateUserBranchesRequest;
import com.b2bfintech.app.service.BranchService;
import com.b2bfintech.app.service.TenantUserProvisioningService;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.common.security.AuthenticatedUser;
import com.b2bfintech.common.security.ClientScopeGuard;
import com.b2bfintech.organisation.entity.AppUser;
import com.b2bfintech.organisation.entity.Branch;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.entity.UserTypes;
import com.b2bfintech.organisation.service.ClientService;
import com.b2bfintech.organisation.service.TenantUserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/** Corporate Admin or Vendor Admin manages staff strictly within their own organisation. */
@RestController
@RequestMapping("/api/v1/clients/{clientId}/users")
@PreAuthorize("hasAnyRole('CORP_ADMIN','VENDOR_ADMIN')")
public class ClientStaffController {

    private final ClientService clientService;
    private final TenantUserService tenantUserService;
    private final TenantUserProvisioningService provisioningService;
    private final BranchService branchService;

    public ClientStaffController(
            ClientService clientService,
            TenantUserService tenantUserService,
            TenantUserProvisioningService provisioningService,
            BranchService branchService) {
        this.clientService = clientService;
        this.tenantUserService = tenantUserService;
        this.provisioningService = provisioningService;
        this.branchService = branchService;
    }

    @GetMapping
    public List<ClientUserDto> list(
            @PathVariable String clientId, @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCanAccess(principal, clientId);
        Client client = clientService.getById(clientId);
        boolean corporate = client.getClientType() == Client.ClientType.CORPORATE;
        List<AppUser> users = tenantUserService.listForClient(clientId);
        java.util.Map<String, List<Branch>> branchesByUser = corporate
                ? branchService.branchesByUser(clientId, users.stream().map(AppUser::getUserId).toList())
                : java.util.Map.of();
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

    @GetMapping("/{userId}")
    public ClientUserDetailDto get(
            @PathVariable String clientId,
            @PathVariable String userId,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCanAccess(principal, clientId);
        AppUser user = requireClientUser(clientId, userId);
        return toDetailDto(clientId, user);
    }

    @PutMapping("/{userId}")
    public ClientUserDetailDto update(
            @PathVariable String clientId,
            @PathVariable String userId,
            @Valid @RequestBody UpdateClientUserRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCanAccess(principal, clientId);
        AppUser existing = requireClientUser(clientId, userId);
        Client client = clientService.getById(clientId);
        boolean vendor = client.getClientType() == Client.ClientType.VENDOR;
        Set<String> allowed = vendor ? UserTypes.VENDOR_ASSIGNABLE_ROLES : UserTypes.CORPORATE_ASSIGNABLE_ROLES;
        if (!allowed.contains(request.role())) {
            throw new BadRequestException("role must be one of " + allowed);
        }
        boolean demotingAdmin = (existing.hasUserType(AppUser.UserType.CORP_ADMIN) && !"CORP_ADMIN".equals(request.role()))
                || (existing.hasUserType(AppUser.UserType.VENDOR_ADMIN) && !"VENDOR_ADMIN".equals(request.role()));
        if (demotingAdmin && isLastActiveAdmin(clientId, existing)) {
            throw new BadRequestException("Cannot remove admin access from the last active admin");
        }
        String rawEmail = (request.email() == null || request.email().isBlank()) ? null : request.email().trim();
        AppUser updated = provisioningService.updateUserProfile(userId, request.fullName().trim(), rawEmail, request.role());
        return toDetailDto(clientId, updated);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @org.springframework.transaction.annotation.Transactional
    public ClientUserDto add(
            @PathVariable String clientId,
            @Valid @RequestBody AddClientUserRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCanAccess(principal, clientId);
        Client client = clientService.getById(clientId);
        Set<String> allowedRoles = client.getClientType() == Client.ClientType.VENDOR
                ? UserTypes.VENDOR_ASSIGNABLE_ROLES
                : UserTypes.CORPORATE_ASSIGNABLE_ROLES;
        if (!allowedRoles.contains(request.role())) {
            throw new BadRequestException("role must be one of " + allowedRoles);
        }
        String rawEmail = (request.email() == null || request.email().isBlank()) ? null : request.email().trim();
        var provisioned = provisioningService.createClientUserWithBranches(
                request.phoneNumber(), request.fullName(), request.role(), client, rawEmail, request.password(),
                request.branchId());
        return ClientUserDto.from(provisioned.user(), provisioned.screenRole(), provisioned.branches());
    }

    @PutMapping("/{userId}/branches")
    @PreAuthorize("hasRole('CORP_ADMIN')")
    public ClientUserDto updateUserBranches(
            @PathVariable String clientId,
            @PathVariable String userId,
            @RequestBody UpdateUserBranchesRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCorporateAccess(principal, clientId);
        AppUser user = requireClientUser(clientId, userId);
        List<Branch> assigned = branchService.setBranchesForUser(clientId, userId, request.resolvedBranchIds());
        return ClientUserDto.from(user, branchService.screenRole(user), assigned);
    }

    @PatchMapping("/{userId}/password")
    public void setPassword(
            @PathVariable String clientId,
            @PathVariable String userId,
            @Valid @RequestBody SetPasswordRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCanAccess(principal, clientId);
        requireClientUser(clientId, userId);
        provisioningService.setUserPassword(userId, request.password());
    }

    @PatchMapping("/{userId}/suspend")
    public void suspend(
            @PathVariable String clientId,
            @PathVariable String userId,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCanAccess(principal, clientId);
        AppUser target = requireClientUser(clientId, userId);
        if (isLastActiveAdmin(clientId, target)) {
            throw new BadRequestException("Cannot suspend the last active admin");
        }
        provisioningService.suspendUser(userId);
    }

    @PatchMapping("/{userId}/reactivate")
    public void reactivate(
            @PathVariable String clientId,
            @PathVariable String userId,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCanAccess(principal, clientId);
        requireClientUser(clientId, userId);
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

    private ClientUserDetailDto toDetailDto(String clientId, AppUser user) {
        Client client = clientService.getById(clientId);
        boolean vendor = client.getClientType() == Client.ClientType.VENDOR;
        String scope = vendor ? "VENDOR" : "CORPORATE";
        String role = vendor ? user.getRole().getName() : branchService.screenRole(user);
        List<ClientController.UserBranchDto> branches = List.of();
        if (!vendor) {
            branches = branchService.branchesForUser(clientId, user.getUserId()).stream()
                    .map(ClientController.UserBranchDto::from)
                    .toList();
        }
        return new ClientUserDetailDto(
                user.getId(),
                user.getPhoneNumber(),
                user.getUserCode(),
                user.getFullName(),
                user.getEmail(),
                scope,
                role,
                user.getStatus().name(),
                user.getCreatedOn(),
                client.getId(),
                client.getClientName(),
                client.getClientCode(),
                branches);
    }

    public record UpdateClientUserRequest(
            @NotBlank String fullName,
            @jakarta.validation.constraints.Email String email,
            @NotBlank String role) {
    }

    public record ClientUserDetailDto(
            String id,
            String phoneNumber,
            String userCode,
            String fullName,
            String email,
            String scope,
            String role,
            String status,
            java.time.Instant createdAt,
            String clientId,
            String clientName,
            String clientCode,
            List<ClientController.UserBranchDto> branches) {
    }

    public record SetPasswordRequest(@NotBlank @Size(min = 6, max = 72) String password) {
    }
}
