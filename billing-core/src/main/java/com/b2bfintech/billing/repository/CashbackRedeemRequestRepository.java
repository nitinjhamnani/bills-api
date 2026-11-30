package com.b2bfintech.billing.repository;

import com.b2bfintech.billing.entity.CashbackRedeemRequest;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CashbackRedeemRequestRepository extends JpaRepository<CashbackRedeemRequest, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM CashbackRedeemRequest r WHERE r.id = :id")
    Optional<CashbackRedeemRequest> lockById(@Param("id") UUID id);

    long countByStatus(CashbackRedeemRequest.Status status);

    List<CashbackRedeemRequest> findAllByOrderByRequestedAtDesc();

    List<CashbackRedeemRequest> findByCorporateIdAndOwnerTypeOrderByRequestedAtDesc(
            String corporateId, CashbackRedeemRequest.OwnerType ownerType);

    List<CashbackRedeemRequest> findByAgentUserIdOrderByRequestedAtDesc(String agentUserId);

    @Query("""
            select coalesce(sum(request.amount), 0)
            from CashbackRedeemRequest request
            where request.corporateId = :corporateId
              and request.ownerType = :ownerType
              and request.status = :status
            """)
    BigDecimal sumForCorporate(
            @Param("corporateId") String corporateId,
            @Param("ownerType") CashbackRedeemRequest.OwnerType ownerType,
            @Param("status") CashbackRedeemRequest.Status status);

    @Query("""
            select coalesce(sum(request.amount), 0)
            from CashbackRedeemRequest request
            where request.agentUserId = :agentUserId
              and request.status = :status
            """)
    BigDecimal sumForAgent(
            @Param("agentUserId") String agentUserId,
            @Param("status") CashbackRedeemRequest.Status status);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CashbackRedeemRequest r where r.corporateId = :corpId")
    int deleteByCorporateId(@Param("corpId") String corpId);
}
