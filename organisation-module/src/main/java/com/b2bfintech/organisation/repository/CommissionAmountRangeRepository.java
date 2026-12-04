package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.CommissionAmountRange;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface CommissionAmountRangeRepository extends JpaRepository<CommissionAmountRange, UUID> {
    List<CommissionAmountRange> findAllByOrderByOperatorNameAscMinAmountAsc();

    List<CommissionAmountRange> findByCategoryIdOrderByOperatorNameAscMinAmountAsc(UUID categoryId);

    List<CommissionAmountRange> findByCategoryIdAndOperatorIdOrderByMinAmountAsc(UUID categoryId, String operatorId);

    List<CommissionAmountRange> findByCategoryIdAndOperatorIdAndActiveTrue(UUID categoryId, String operatorId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update CommissionAmountRange r set r.active = :active where r.id = :id")
    int updateActiveStatus(@Param("id") UUID id, @Param("active") boolean active);
}
