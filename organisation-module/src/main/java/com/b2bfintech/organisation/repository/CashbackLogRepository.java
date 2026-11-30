package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.CashbackLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface CashbackLogRepository extends JpaRepository<CashbackLog, UUID> {

    List<CashbackLog> findByCashbackIdOrderByCreatedAtDesc(UUID cashbackId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CashbackLog cl where cl.cashbackId in (select c.id from Cashback c where c.corporateId = :corpId)")
    int deleteByCorporateId(@Param("corpId") String corpId);
}
