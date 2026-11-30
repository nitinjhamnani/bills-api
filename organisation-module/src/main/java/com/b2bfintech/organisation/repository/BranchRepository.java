package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.Branch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BranchRepository extends JpaRepository<Branch, String> {
    List<Branch> findBySourceIdOrderByNameAsc(String sourceId);

    Optional<Branch> findBySourceIdAndCode(String sourceId, String code);

    long countBySourceId(String sourceId);

    @Query("select br.branchId from Branch br where br.sourceId = :corpId")
    List<String> findIdsBySourceId(@Param("corpId") String corpId);

    @Query("select b.sourceId as sourceId, count(b) as branchCount from Branch b group by b.sourceId")
    List<BranchCount> countGroupedBySourceId();

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Branch br set br.active = :active where br.branchId = :branchId and br.sourceId = :sourceId")
    int updateActiveStatus(
            @Param("branchId") String branchId,
            @Param("sourceId") String sourceId,
            @Param("active") boolean active);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Branch br where br.sourceId = :corpId")
    int deleteBySourceId(@Param("corpId") String corpId);

    interface BranchCount {
        String getSourceId();
        long getBranchCount();
    }
}
