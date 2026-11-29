package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.CashbackLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CashbackLogRepository extends JpaRepository<CashbackLog, UUID> {

    List<CashbackLog> findByCashbackIdOrderByCreatedAtDesc(UUID cashbackId);
}
