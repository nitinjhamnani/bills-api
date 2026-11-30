package com.b2bfintech.client.repository;

import com.b2bfintech.client.entity.SupportTicketRead;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SupportTicketReadRepository extends JpaRepository<SupportTicketRead, UUID> {
    Optional<SupportTicketRead> findByTicketIdAndUserId(UUID ticketId, String userId);

    List<SupportTicketRead> findByUserIdAndTicketIdIn(String userId, Collection<UUID> ticketIds);

    @Modifying(flushAutomatically = true)
    @Query("update SupportTicketRead r set r.lastReadAt = :now where r.ticketId = :ticketId and r.userId = :userId")
    int touchLastRead(@Param("ticketId") UUID ticketId, @Param("userId") String userId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from SupportTicketRead r where r.ticketId in (select t.id from SupportTicket t where t.clientId = :corpId)")
    int deleteByTicketClientId(@Param("corpId") String corpId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from SupportTicketRead r where r.userId in :userIds")
    int deleteByUserIdIn(@Param("userIds") Collection<String> userIds);
}
