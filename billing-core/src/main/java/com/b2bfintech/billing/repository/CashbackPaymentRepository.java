package com.b2bfintech.billing.repository;

import com.b2bfintech.billing.entity.CashbackPayment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface CashbackPaymentRepository extends JpaRepository<CashbackPayment, UUID> {

    List<CashbackPayment> findAllByOrderByBillPaidOnDesc();

    List<CashbackPayment> findByCorporateIdAndPayeeTypeOrderByBillPaidOnDesc(
            String corporateId, CashbackPayment.PayeeType payeeType);

    List<CashbackPayment> findByAgentUserIdAndPayeeTypeOrderByBillPaidOnDesc(
            String agentUserId, CashbackPayment.PayeeType payeeType);

    List<CashbackPayment> findByPayeeTypeAndAgentUserIdIsNullOrderByBillPaidOnDesc(
            CashbackPayment.PayeeType payeeType);

    boolean existsByBillPaymentId(UUID billPaymentId);

    @Query("""
            select coalesce(sum(payment.cashbackAmount), 0)
            from CashbackPayment payment
            where payment.corporateId = :corporateId
              and payment.payeeType = :payeeType
            """)
    BigDecimal sumForCorporate(
            @Param("corporateId") String corporateId,
            @Param("payeeType") CashbackPayment.PayeeType payeeType);

    @Query("""
            select coalesce(sum(payment.cashbackAmount), 0)
            from CashbackPayment payment
            where payment.agentUserId = :agentUserId
              and payment.payeeType = :payeeType
            """)
    BigDecimal sumForAgent(
            @Param("agentUserId") String agentUserId,
            @Param("payeeType") CashbackPayment.PayeeType payeeType);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CashbackPayment cp where cp.corporateId = :corpId")
    int deleteByCorporateId(@Param("corpId") String corpId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CashbackPayment cp where cp.billPaymentId in :paymentIds")
    int deleteByBillPaymentIdIn(@Param("paymentIds") Collection<UUID> paymentIds);
}
