package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.VendorAssignmentUsage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public interface VendorAssignmentUsageRepository extends JpaRepository<VendorAssignmentUsage, UUID> {

    @Query("""
            select coalesce(sum(u.amount), 0)
            from VendorAssignmentUsage u
            where u.vendorId = :vendorId
              and u.assignedAt >= :from
              and u.assignedAt < :to
            """)
    BigDecimal sumAmount(
            @Param("vendorId") String vendorId,
            @Param("from") Instant from,
            @Param("to") Instant to);
}
