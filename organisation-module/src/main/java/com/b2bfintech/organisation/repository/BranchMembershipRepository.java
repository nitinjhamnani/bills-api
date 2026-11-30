package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.BranchMembership;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BranchMembershipRepository extends JpaRepository<BranchMembership, BranchMembership.Key> {

    boolean existsByUserIdAndBranchId(String userId, String branchId);

    Optional<BranchMembership> findByUserIdAndBranchId(String userId, String branchId);

    List<BranchMembership> findByUserIdIn(Collection<String> userIds);

    List<BranchMembership> findByBranchIdIn(Collection<String> branchIds);

    @Query("SELECT m.branchId FROM BranchMembership m WHERE m.userId = :userId")
    List<String> findBranchIdsByUserId(@Param("userId") String userId);

    @Query("SELECT m.userId FROM BranchMembership m WHERE m.branchId = :branchId")
    List<String> findUserIdsByBranchId(@Param("branchId") String branchId);

    long countByBranchId(String branchId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BranchMembership m where m.userId = :userId and m.branchId = :branchId")
    int deleteByUserIdAndBranchId(@Param("userId") String userId, @Param("branchId") String branchId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BranchMembership m where m.userId = :userId and m.branchId not in :branchIds")
    int deleteByUserIdAndBranchIdNotIn(@Param("userId") String userId, @Param("branchIds") Collection<String> branchIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BranchMembership m where m.userId = :userId")
    int deleteAllByUserId(@Param("userId") String userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BranchMembership m where m.branchId = :branchId and m.userId not in :userIds")
    int deleteByBranchIdAndUserIdNotIn(@Param("branchId") String branchId, @Param("userIds") Collection<String> userIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BranchMembership m where m.branchId = :branchId")
    int deleteAllByBranchId(@Param("branchId") String branchId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BranchMembership m where m.branchId in (select br.branchId from Branch br where br.sourceId = :corpId)")
    int deleteByCorporateBranches(@Param("corpId") String corpId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BranchMembership m where m.userId in :userIds")
    int deleteByUserIdIn(@Param("userIds") Collection<String> userIds);
}
