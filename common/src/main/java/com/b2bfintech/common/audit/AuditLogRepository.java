package com.b2bfintech.common.audit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {
    List<AuditLog> findAllByOrderByCreatedAtDesc();
    List<AuditLog> findByCreatedAtBetweenOrderByCreatedAtDesc(Instant from, Instant to);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AuditLog a where a.entityType = 'Client' and a.entityId = :corpId")
    int deleteByClientEntity(@Param("corpId") String corpId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AuditLog a where a.actorUserId in :userIds")
    int deleteByActorUserIdIn(@Param("userIds") Collection<String> userIds);
}
