package com.b2bfintech.client.repository;

import com.b2bfintech.client.entity.SupportTicketMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface SupportTicketMessageRepository extends JpaRepository<SupportTicketMessage, UUID> {
    List<SupportTicketMessage> findByTicketIdOrderByCreatedAtAsc(UUID ticketId);

    List<SupportTicketMessage> findByTicketIdInOrderByCreatedAtDesc(Collection<UUID> ticketIds);

    interface TicketLatestTime {
        UUID getTicketId();
        Instant getLatestAt();
    }

    @Query("""
            select m.ticketId as ticketId, max(m.createdAt) as latestAt
              from SupportTicketMessage m
             where m.ticketId in :ticketIds
               and m.authorSide = :side
             group by m.ticketId
            """)
    List<TicketLatestTime> findLatestMessageTimesByTicketIdInAndAuthorSide(
            @Param("ticketIds") Collection<UUID> ticketIds,
            @Param("side") SupportTicketMessage.AuthorSide side);

    @Query("""
            select m from SupportTicketMessage m
             where m.ticketId in :ticketIds
               and m.createdAt = (
                   select max(m2.createdAt)
                     from SupportTicketMessage m2
                    where m2.ticketId = m.ticketId
               )
             order by m.createdAt desc
            """)
    List<SupportTicketMessage> findLatestMessagesByTicketIdIn(@Param("ticketIds") Collection<UUID> ticketIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from SupportTicketMessage m where m.ticketId in (select t.id from SupportTicket t where t.clientId = :corpId)")
    int deleteByTicketClientId(@Param("corpId") String corpId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from SupportTicketMessage m where m.authorUserId in :userIds")
    int deleteByAuthorUserIdIn(@Param("userIds") Collection<String> userIds);
}
