package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.Cashback;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CashbackRepository extends JpaRepository<Cashback, UUID> {

    List<Cashback> findByCorporateIdOrderByCreatedAtDesc(String corporateId);

    Optional<Cashback> findByCorporateIdAndOperatorIdAndActiveTrue(String corporateId, String operatorId);

    @Modifying(flushAutomatically = true)
    @Query("""
            update Cashback c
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

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Cashback c where c.corporateId = :corpId")
    int deleteByCorporateId(@Param("corpId") String corpId);
}
