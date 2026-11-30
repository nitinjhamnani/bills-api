package com.b2bfintech.platform.repository;

import com.b2bfintech.platform.entity.AuthSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AuthSessionRepository extends JpaRepository<AuthSession, UUID> {

    List<AuthSession> findByUserIdAndRevokedOnIsNull(String userId);

    List<AuthSession> findByClientIdAndRevokedOnIsNull(String clientId);

    Optional<AuthSession> findByRefreshHash(String refreshHash);

    Optional<AuthSession> findByPrevRefreshHashAndRevokedOnIsNull(String prevRefreshHash);

    @Query("select s.sessionId from AuthSession s where s.userId = :userId and s.revokedOn is null")
    List<UUID> findActiveSessionIdsByUserId(@Param("userId") String userId);

    @Query("select s.sessionId from AuthSession s where s.clientId = :clientId and s.revokedOn is null")
    List<UUID> findActiveSessionIdsByClientId(@Param("clientId") String clientId);

    @Modifying(flushAutomatically = true)
    @Query("update AuthSession s set s.lastSeenOn = :now where s.sessionId = :sessionId and s.revokedOn is null")
    int touchLastSeen(@Param("sessionId") UUID sessionId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthSession s set s.revokedOn = :now, s.revokedReason = :reason where s.sessionId = :sessionId and s.revokedOn is null")
    int revokeById(@Param("sessionId") UUID sessionId, @Param("now") Instant now, @Param("reason") String reason);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthSession s set s.revokedOn = :now, s.revokedReason = :reason where s.userId = :userId and s.revokedOn is null")
    int revokeActiveByUserId(@Param("userId") String userId, @Param("now") Instant now, @Param("reason") String reason);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthSession s set s.revokedOn = :now, s.revokedReason = :reason where s.clientId = :clientId and s.revokedOn is null")
    int revokeActiveByClientId(@Param("clientId") String clientId, @Param("now") Instant now, @Param("reason") String reason);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AuthSession s where s.clientId = :corpId")
    int deleteByClientId(@Param("corpId") String corpId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AuthSession s where s.userId in :userIds")
    int deleteByUserIdIn(@Param("userIds") Collection<String> userIds);
}
