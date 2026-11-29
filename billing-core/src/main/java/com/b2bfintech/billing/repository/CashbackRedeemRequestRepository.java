package com.b2bfintech.billing.repository;

import com.b2bfintech.billing.entity.CashbackRedeemRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface CashbackRedeemRequestRepository extends JpaRepository<CashbackRedeemRequest, UUID> {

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
}
