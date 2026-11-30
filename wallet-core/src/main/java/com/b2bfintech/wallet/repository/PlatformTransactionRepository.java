package com.b2bfintech.wallet.repository;

import com.b2bfintech.wallet.entity.PlatformTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PlatformTransactionRepository extends JpaRepository<PlatformTransaction, UUID> {
    List<PlatformTransaction> findByWalletIdOrderByCreatedAtDesc(UUID walletId);

    List<PlatformTransaction> findAllByOrderByCreatedAtDesc();

    List<PlatformTransaction> findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(Instant from, Instant to);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PlatformTransaction pt where pt.walletId in (select w.id from WalletAccount w where w.walletUserId = :corpId)")
    int deleteByWalletOwnerId(@Param("corpId") String corpId);
}
