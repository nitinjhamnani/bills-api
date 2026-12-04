package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.Commission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommissionRepository extends JpaRepository<Commission, UUID> {
    @Query("select c from Commission c join fetch c.amountRange")
    List<Commission> findAllWithRange();

    @Query("select c from Commission c join fetch c.amountRange where c.vendorId = :vendorId")
    List<Commission> findByVendorWithRange(@Param("vendorId") String vendorId);

    @Query("select c from Commission c join fetch c.amountRange where c.id = :id")
    Optional<Commission> findOneWithRange(@Param("id") UUID id);

    @Query("""
            select c from Commission c
            join fetch c.amountRange r
            where r.categoryId = :categoryId
              and r.operatorId = :operatorId
            """)
    List<Commission> findByOperator(@Param("categoryId") UUID categoryId, @Param("operatorId") String operatorId);

    List<Commission> findByVendorIdAndAmountRange_IdAndActiveTrue(String vendorId, UUID rangeId);

    @Modifying(flushAutomatically = true)
    @Query("""
            update Commission c
               set c.active = :active,
                   c.updatedById = :updatedById,
                   c.updatedAt = :updatedAt
             where c.id = :id
            """)
    int updateActiveStatus(
            @Param("id") UUID id,
            @Param("active") boolean active,
            @Param("updatedById") String updatedById,
            @Param("updatedAt") Instant updatedAt);

    @Modifying(flushAutomatically = true)
    @Query("""
            update Commission c
               set c.status = :approvedStatus,
                   c.updatedById = :updatedById,
                   c.updatedAt = :updatedAt
             where c.id = :id
               and c.status <> :approvedStatus
            """)
    int markApproved(
            @Param("id") UUID id,
            @Param("updatedById") String updatedById,
            @Param("updatedAt") Instant updatedAt,
            @Param("approvedStatus") Commission.Status approvedStatus);

    default int markApproved(UUID id, String updatedById, Instant updatedAt) {
        return markApproved(id, updatedById, updatedAt, Commission.Status.APPROVED);
    }
}
