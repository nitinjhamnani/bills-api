package com.b2bfintech.billing.repository;

import com.b2bfintech.billing.entity.BillDispute;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface BillDisputeRepository extends JpaRepository<BillDispute, UUID> {
    List<BillDispute> findByBillPaymentId(UUID billPaymentId);
    List<BillDispute> findAllByOrderByCreatedAtDesc();

    long countByStatusIn(Collection<BillDispute.Status> statuses);

    @Modifying(flushAutomatically = true)
    @Query("""
            update BillDispute d
               set d.status = :nextStatus,
                   d.resolutionNotes = :notes,
                   d.resolvedBy = :resolvedBy,
                   d.updatedAt = :updatedAt
             where d.id = :id
               and d.status in :openStatuses
            """)
    int resolveOpenDispute(
            @Param("id") UUID id,
            @Param("nextStatus") BillDispute.Status nextStatus,
            @Param("notes") String notes,
            @Param("resolvedBy") String resolvedBy,
            @Param("updatedAt") Instant updatedAt,
            @Param("openStatuses") Collection<BillDispute.Status> openStatuses);

    default int resolveOpenDispute(
            UUID id, BillDispute.Status nextStatus, String notes, String resolvedBy, Instant updatedAt) {
        return resolveOpenDispute(
                id, nextStatus, notes, resolvedBy, updatedAt,
                List.of(BillDispute.Status.RAISED, BillDispute.Status.UNDER_REVIEW));
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BillDispute d where d.billPaymentId in :paymentIds")
    int deleteByBillPaymentIdIn(@Param("paymentIds") Collection<UUID> paymentIds);
}
