package com.b2bfintech.organisation.service;

import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.organisation.entity.AppUser;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.entity.UserTypes;
import com.b2bfintech.organisation.repository.AppUserRepository;
import com.b2bfintech.organisation.util.UserCodeGenerator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Creates and reads people across Platform, Corporates, and Vendors. */
@Service
public class TenantUserService {

    private static final List<AppUser.UserType> SUPERADMIN_TYPES = List.of(
            AppUser.UserType.SUPER_ADMIN, AppUser.UserType.ORG_SUPERADMIN);

    private final AppUserRepository appUserRepository;

    public TenantUserService(AppUserRepository appUserRepository) {
        this.appUserRepository = appUserRepository;
    }

    @Transactional
    public AppUser createUser(String phoneNumber, String fullName, String roleName) {
        return createUser(phoneNumber, fullName, roleName, null, null, null, null, null);
    }

    @Transactional
    public AppUser createUser(String phoneNumber, String fullName, String roleName, Client client) {
        return createUser(phoneNumber, fullName, roleName, client, null, null, null, null);
    }

    @Transactional
    public AppUser createUser(String phoneNumber, String fullName, String roleName, Client client, String email) {
        return createUser(phoneNumber, fullName, roleName, client, email, null, null, null);
    }

    @Transactional
    public AppUser createUser(
            String phoneNumber, String fullName, String roleName, Client client, String email, String passwordHash) {
        return createUser(phoneNumber, fullName, roleName, client, email, passwordHash, null, null);
    }

    @Transactional
    public AppUser createUser(
            String phoneNumber,
            String fullName,
            String roleName,
            Client client,
            String email,
            String passwordHash,
            String createdById,
            String createdByType) {
        if (passwordHash == null || passwordHash.isBlank()) {
            throw new BadRequestException("Password is required");
        }
        if (appUserRepository.findByPhoneNumber(phoneNumber).isPresent()) {
            throw new BadRequestException("A user with phone number " + phoneNumber + " already exists in this organisation");
        }
        AppUser user = new AppUser();
        user.setUserId(generateUniqueUserId());
        user.setPhone(phoneNumber);
        user.setName(fullName);
        user.setEmail(email);
        user.setUserType(UserTypes.fromRole(roleName, client == null ? null : client.getClientType()));
        user.setUserOrgId(UserTypes.organisationId(client));
        user.setPassword(passwordHash);
        user.setCreatedById(createdById);
        user.setCreatedByType(createdByType);
        user.setActive(true);
        return appUserRepository.save(user);
    }

    /** The first Paytrix account. Later Paytrix admins are {@link AppUser.UserType#ORG_ADMIN}. */
    @Transactional
    public AppUser createSuperAdmin(String phoneNumber, String fullName, String passwordHash) {
        return createSuperAdmin(phoneNumber, null, fullName, passwordHash);
    }

    @Transactional
    public AppUser createSuperAdmin(String phoneNumber, String email, String fullName, String passwordHash) {
        if (passwordHash == null || passwordHash.isBlank()) {
            throw new BadRequestException("Password is required");
        }
        AppUser user = new AppUser();
        user.setUserId(generateUniqueUserId());
        user.setPhone(phoneNumber);
        user.setEmail((email == null || email.isBlank()) ? null : email.trim());
        user.setName(fullName);
        user.setUserType(AppUser.UserType.SUPER_ADMIN);
        user.setUserOrgId(AppUser.PAYTRIX);
        user.setCreatedByType("SUPER_ADMIN");
        user.setPassword(passwordHash);
        user.setActive(true);
        return appUserRepository.save(user);
    }

    @Transactional(readOnly = true)
    public AppUser getByPhoneNumber(String phoneNumber) {
        return appUserRepository.findByPhoneNumber(phoneNumber)
                .orElseThrow(() -> new ResourceNotFoundException("User not found for phone number " + phoneNumber));
    }

    @Transactional(readOnly = true)
    public AppUser getById(String userId) {
        return appUserRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    @Transactional
    public AppUser updateProfile(String userId, String fullName, String email, String roleName) {
        AppUser user = getById(userId);
        if (user.isSuperAdmin()) {
            throw new BadRequestException("The platform superadmin cannot be modified");
        }
        AppUser.UserType nextType = UserTypes.fromRole(roleName, clientType(user));
        appUserRepository.updateManagedProfile(userId, fullName, email, nextType);
        user.setName(fullName);
        user.setEmail(email);
        user.setUserType(nextType);
        return user;
    }

    @Transactional(readOnly = true)
    public List<AppUser> listAll() {
        return appUserRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<AppUser> listPlatformUsers() {
        return appUserRepository.findPlatformUsers(AppUser.PAYTRIX, SUPERADMIN_TYPES);
    }

    @Transactional(readOnly = true)
    public List<AppUser> listDirectoryUsers() {
        return appUserRepository.findDirectoryUsers(SUPERADMIN_TYPES);
    }

    @Transactional(readOnly = true)
    public List<AppUser> listForClient(String clientId) {
        return appUserRepository.findByUserOrgId(clientId);
    }

    @Transactional(readOnly = true)
    public List<AppUser> listActiveCorpAdmins(java.util.Collection<String> corpIds) {
        if (corpIds == null || corpIds.isEmpty()) {
            return List.of();
        }
        return appUserRepository.findActiveByUserOrgIdInAndUserType(corpIds, AppUser.UserType.CORP_ADMIN);
    }

    @Transactional
    public void suspend(String userId) {
        AppUser user = getById(userId);
        if (user.isSuperAdmin()) {
            throw new BadRequestException("The platform superadmin cannot be suspended");
        }
        appUserRepository.updateActiveStatus(userId, false);
    }

    @Transactional
    public void reactivate(String userId) {
        getById(userId);
        appUserRepository.updateActiveStatus(userId, true);
    }

    @Transactional
    public void setPassword(String userId, String passwordHash) {
        if (passwordHash == null || passwordHash.isBlank()) {
            throw new BadRequestException("Password is required");
        }
        getById(userId);
        appUserRepository.updatePasswordHash(userId, passwordHash);
    }

    private Client.ClientType clientType(AppUser user) {
        if (user.hasUserType(AppUser.UserType.VENDOR_ADMIN) || user.hasUserType(AppUser.UserType.VENDOR_USER)) {
            return Client.ClientType.VENDOR;
        }
        if (user.isPaytrix()) {
            return null;
        }
        return Client.ClientType.CORPORATE;
    }

    private String generateUniqueUserId() {
        String code;
        int attempts = 0;
        do {
            code = UserCodeGenerator.generate();
            attempts++;
        } while (appUserRepository.existsById(code) && attempts < 20);
        if (appUserRepository.existsById(code)) {
            throw new BadRequestException("Could not assign a user code");
        }
        return code;
    }
}
