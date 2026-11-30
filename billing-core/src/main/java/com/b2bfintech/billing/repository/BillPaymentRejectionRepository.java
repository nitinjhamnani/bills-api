package com.b2bfintech.billing.repository;

import com.b2bfintech.billing.entity.BillPaymentRejection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface BillPaymentRejectionRepository extends JpaRepository<BillPaymentRejection, UUID> {
    List<BillPaymentRejection> findByBillPaymentId(UUID billPaymentId);

    List<BillPaymentRejection> findByBillPaymentIdIn(Collection<UUID> billPaymentIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BillPaymentRejection r where r.billPaymentId in :paymentIds")
    int deleteByBillPaymentIdIn(@Param("paymentIds") Collection<UUID> paymentIds);
}
