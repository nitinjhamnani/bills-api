package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.ClientCategoryConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ClientCategoryConfigRepository extends JpaRepository<ClientCategoryConfig, UUID> {
    List<ClientCategoryConfig> findByClientId(String clientId);

    Optional<ClientCategoryConfig> findByClientIdAndCategoryId(String clientId, String categoryId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from ClientCategoryConfig c where c.clientId = :corpId")
    int deleteByClientId(@Param("corpId") String corpId);
}
