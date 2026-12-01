package com.b2bfintech.billing.repository;

import com.b2bfintech.billing.entity.BillGenerationDay;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface BillGenerationDayRepository extends JpaRepository<BillGenerationDay, UUID> {

    boolean existsByCategoryIdAndOperatorIdAndDayNumberAndDayName(
            UUID categoryId, String operatorId, int dayNumber, String dayName);

    List<BillGenerationDay> findByCategoryIdAndOperatorIdOrderByDayNumberAsc(UUID categoryId, String operatorId);
}
