package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.Cashback;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CashbackRepository extends JpaRepository<Cashback, UUID> {

    List<Cashback> findByCorporateIdOrderByCreatedAtDesc(String corporateId);

    Optional<Cashback> findByCorporateIdAndOperatorIdAndActiveTrue(String corporateId, String operatorId);
}
