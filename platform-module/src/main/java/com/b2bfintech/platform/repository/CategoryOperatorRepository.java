package com.b2bfintech.platform.repository;

import com.b2bfintech.common.spi.bbps.BbpsProvider;
import com.b2bfintech.platform.entity.CategoryOperatorEntity;
import com.b2bfintech.platform.model.CategoryOperator;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CategoryOperatorRepository extends JpaRepository<CategoryOperatorEntity, UUID> {

    boolean existsByCategoryId(UUID categoryId);

    List<CategoryOperatorEntity> findByCategoryIdOrderByOperatorNameAsc(UUID categoryId);

    List<CategoryOperatorEntity> findByCategoryIdAndActiveTrueOrderByOperatorNameAsc(UUID categoryId);

    List<CategoryOperatorEntity> findByCategoryIdAndOperatorId(UUID categoryId, String operatorId);

    Optional<CategoryOperatorEntity> findFirstByOperatorIdAndActiveTrueOrderByOperatorParamsAsc(String operatorId);

    List<CategoryOperatorEntity> findByOperatorIdAndActiveTrue(String operatorId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update CategoryOperatorEntity o
               set o.active = :active
             where o.categoryId = :categoryId
               and o.operatorId = :operatorId
            """)
    int updateOperatorActive(
            @Param("categoryId") UUID categoryId,
            @Param("operatorId") String operatorId,
            @Param("active") boolean active);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update CategoryOperatorEntity o
               set o.operatorParams = :operatorParams
             where o.operatorId = :operatorId
               and o.active = true
            """)
    int updateActiveOperatorParams(
            @Param("operatorId") String operatorId,
            @Param("operatorParams") String operatorParams);

    default List<CategoryOperator> findAllByCategory(UUID categoryId) {
        return findByCategoryIdOrderByOperatorNameAsc(categoryId).stream()
                .map(CategoryOperatorEntity::toModel)
                .toList();
    }

    default List<CategoryOperator> findActiveByCategory(UUID categoryId) {
        return findByCategoryIdAndActiveTrueOrderByOperatorNameAsc(categoryId).stream()
                .map(CategoryOperatorEntity::toModel)
                .toList();
    }

    @Transactional
    default Optional<CategoryOperator> setOperatorActive(UUID categoryId, String operatorId, boolean active) {
        int updated = updateOperatorActive(categoryId, operatorId, active);
        if (updated == 0) {
            return Optional.empty();
        }
        return findByCategoryIdAndOperatorId(categoryId, operatorId).stream()
                .findFirst()
                .map(CategoryOperatorEntity::toModel);
    }

    default Optional<CategoryOperator> findActiveByOperatorId(String operatorId) {
        return findFirstByOperatorIdAndActiveTrueOrderByOperatorParamsAsc(operatorId).map(CategoryOperatorEntity::toModel);
    }

    @Transactional
    default void insertAll(UUID categoryId, String provider, List<BbpsProvider.ProviderBiller> operators) {
        saveAll(operators.stream().map(operator -> {
            CategoryOperatorEntity row = new CategoryOperatorEntity();
            row.setId(UUID.randomUUID());
            row.setOperatorName(operator.name());
            row.setOperatorId(operator.billerId());
            row.setProvider(provider);
            row.setCategoryId(categoryId);
            row.setActive(true);
            return row;
        }).toList());
    }

    @Transactional
    default void saveParams(String operatorId, String operatorParams) {
        updateActiveOperatorParams(operatorId, operatorParams);
    }
}
