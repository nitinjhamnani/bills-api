package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.ApprovalRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface ApprovalRuleRepository extends JpaRepository<ApprovalRule, UUID> {
    Optional<ApprovalRule> findByActionType(ApprovalRule.ActionType actionType);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update ApprovalRule r
               set r.minAmount = :minAmount,
                   r.requiredApproverCount = :requiredApproverCount,
                   r.updatedAt = :updatedAt
             where r.actionType = :actionType
            """)
    int updateByActionType(
            @Param("actionType") ApprovalRule.ActionType actionType,
            @Param("minAmount") BigDecimal minAmount,
            @Param("requiredApproverCount") int requiredApproverCount,
            @Param("updatedAt") Instant updatedAt);
}
