package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.AppUser;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM AppUser u WHERE u.userId = :id")
    Optional<AppUser> lockById(@Param("id") String id);

    @Query("SELECT u FROM AppUser u WHERE u.phone = :phone")
    Optional<AppUser> findByPhoneNumber(@Param("phone") String phone);

    @Query("SELECT u FROM AppUser u WHERE u.phone = :identifier OR u.email = :identifier")
    Optional<AppUser> findByPhoneNumberOrEmail(@Param("identifier") String identifier);

    boolean existsByPhone(String phone);

    boolean existsByEmail(String email);

    boolean existsByEmailAndUserIdNot(String email, String userId);

    boolean existsByUserType(AppUser.UserType userType);

    List<AppUser> findByUserOrgId(String userOrgId);

    @Query("select u.userId from AppUser u where u.userOrgId = :userOrgId")
    List<String> findIdsByUserOrgId(@Param("userOrgId") String userOrgId);

    @Query("select u from AppUser u where u.userOrgId = :orgId and u.userType not in :excludedTypes")
    List<AppUser> findPlatformUsers(
            @Param("orgId") String orgId,
            @Param("excludedTypes") Collection<AppUser.UserType> excludedTypes);

    @Query("select u from AppUser u where u.userType not in :excludedTypes")
    List<AppUser> findDirectoryUsers(@Param("excludedTypes") Collection<AppUser.UserType> excludedTypes);

    @Query("select u from AppUser u where u.userOrgId in :orgIds and u.userType = :userType and u.active = true")
    List<AppUser> findActiveByUserOrgIdInAndUserType(
            @Param("orgIds") Collection<String> orgIds,
            @Param("userType") AppUser.UserType userType);

    long countByUserOrgId(String userOrgId);

    List<AppUser> findByUserType(AppUser.UserType userType);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AppUser u set u.active = :active where u.userId = :userId")
    int updateActiveStatus(@Param("userId") String userId, @Param("active") boolean active);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AppUser u set u.password = :passwordHash where u.userId = :userId")
    int updatePasswordHash(@Param("userId") String userId, @Param("passwordHash") String passwordHash);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AppUser u set u.name = :name, u.email = :email where u.userId = :userId")
    int updateOwnProfile(
            @Param("userId") String userId,
            @Param("name") String name,
            @Param("email") String email);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AppUser u set u.name = :name, u.email = :email, u.userType = :userType where u.userId = :userId")
    int updateManagedProfile(
            @Param("userId") String userId,
            @Param("name") String name,
            @Param("email") String email,
            @Param("userType") AppUser.UserType userType);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AppUser u where u.userOrgId = :corpId")
    int deleteByUserOrgId(@Param("corpId") String corpId);
}
