package com.b2bfintech.billing.repository;

import com.b2bfintech.billing.entity.BillPaymentLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface BillPaymentLogRepository extends JpaRepository<BillPaymentLog, UUID> {
    List<BillPaymentLog> findByBillIdOrderByCreatedAtDesc(String billId);
    List<BillPaymentLog> findByBillPaymentIdOrderByCreatedAtDesc(UUID billPaymentId);

    List<BillPaymentLog> findByBillPaymentIdInAndEventTypeOrderByCreatedAtDesc(
            Collection<UUID> billPaymentIds, BillPaymentLog.EventType eventType);

    List<BillPaymentLog> findByEventTypeAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
            BillPaymentLog.EventType eventType, Instant from, Instant to);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BillPaymentLog l where l.billId in :billIds")
    int deleteByBillIdIn(@Param("billIds") Collection<String> billIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BillPaymentLog l where l.billPaymentId in :paymentIds")
    int deleteByBillPaymentIdIn(@Param("paymentIds") Collection<UUID> paymentIds);
}
