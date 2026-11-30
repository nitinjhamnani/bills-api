package com.b2bfintech.client.repository;

import com.b2bfintech.client.entity.SupportTicket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface SupportTicketRepository extends JpaRepository<SupportTicket, UUID> {
    List<SupportTicket> findByClientIdOrderByCreatedAtDesc(String clientId);
    List<SupportTicket> findAllByOrderByCreatedAtDesc();

    @Query("select t.id from SupportTicket t where t.clientId = :clientId")
    List<UUID> findIdsByClientId(@Param("clientId") String clientId);

    @Query("select t.id from SupportTicket t")
    List<UUID> findAllIds();

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from SupportTicket t where t.clientId = :corpId")
    int deleteByClientId(@Param("corpId") String corpId);

    @Modifying(flushAutomatically = true)
    @Query("""
            update SupportTicket t
               set t.status = :nextStatus,
                   t.pickedUpBy = :actor,
                   t.updatedAt = :updatedAt
             where t.id = :id
               and t.status = :expectedStatus
            """)
    int pickUp(
            @Param("id") UUID id,
            @Param("actor") String actor,
            @Param("updatedAt") Instant updatedAt,
            @Param("expectedStatus") SupportTicket.Status expectedStatus,
            @Param("nextStatus") SupportTicket.Status nextStatus);

    default int pickUp(UUID id, String actor, Instant updatedAt) {
        return pickUp(id, actor, updatedAt, SupportTicket.Status.OPEN, SupportTicket.Status.IN_PROGRESS);
    }

    @Modifying(flushAutomatically = true)
    @Query("""
            update SupportTicket t
               set t.status = :resolvedStatus,
                   t.resolvedBy = :actor,
                   t.resolutionNotes = :resolutionNotes,
                   t.updatedAt = :updatedAt
             where t.id = :id
               and t.status <> :resolvedStatus
            """)
    int resolve(
            @Param("id") UUID id,
            @Param("actor") String actor,
            @Param("resolutionNotes") String resolutionNotes,
            @Param("updatedAt") Instant updatedAt,
            @Param("resolvedStatus") SupportTicket.Status resolvedStatus);

    default int resolve(UUID id, String actor, String resolutionNotes, Instant updatedAt) {
        return resolve(id, actor, resolutionNotes, updatedAt, SupportTicket.Status.RESOLVED);
    }
}
