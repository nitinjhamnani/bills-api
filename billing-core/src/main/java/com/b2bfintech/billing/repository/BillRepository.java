package com.b2bfintech.billing.repository;

import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillFetch;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BillRepository extends JpaRepository<Bill, String> {

    @Override
    @EntityGraph(attributePaths = "latestFetch")
    List<Bill> findAllById(Iterable<String> ids);

    @Query("select b from Bill b left join fetch b.latestFetch where b.sourceId = :clientId order by b.billId desc")
    List<Bill> findByClientIdOrderByCreatedAtDesc(@Param("clientId") String clientId);

    @Query("select b from Bill b left join fetch b.latestFetch order by b.billId desc")
    List<Bill> findAllByOrderByBillIdDesc();

    @Query("select b from Bill b left join fetch b.latestFetch where b.autoFetchEnabled = true and b.inputParamJson is not null")
    List<Bill> findByAutoFetchEnabledTrue();

    Optional<Bill> findFirstBySourceIdAndCategoryNameAndOperatorNameAndPrimaryParamValue(
            String sourceId, String categoryName, String operatorName, String primaryParamValue);

    @Query("""
            select b from Bill b
            left join fetch b.latestFetch
            where lower(trim(b.primaryParamValue)) = lower(trim(:primaryParamValue))
            """)
    List<Bill> findByPrimaryParamValue(@Param("primaryParamValue") String primaryParamValue);

    @Query("select b.billId from Bill b where b.sourceId = :corpId")
    List<String> findIdsBySourceId(@Param("corpId") String corpId);

    @Query("select b.billId from Bill b where b.branchId in :branchIds")
    List<String> findIdsByBranchIdIn(@Param("branchIds") Collection<String> branchIds);

    @Query("select b.billId from Bill b where b.userId in :userIds")
    List<String> findIdsByUserIdIn(@Param("userIds") Collection<String> userIds);

    @Query("""
            select count(b)
              from Bill b
              join b.latestFetch f
             where f.fetchStatus = :successFetch
               and f.billPaymentStatus = :pendingPay
               and (f.billStatus = :dueStatus or f.billAmount > 0)
            """)
    long countDueBills(
            @Param("successFetch") BillFetch.FetchStatus successFetch,
            @Param("pendingPay") BillFetch.PaymentStatus pendingPay,
            @Param("dueStatus") BillFetch.BillStatus dueStatus);

    default long countDueBills() {
        return countDueBills(BillFetch.FetchStatus.SUCCESS, BillFetch.PaymentStatus.PENDING, BillFetch.BillStatus.DUE);
    }

    @Query("""
            select b
              from Bill b
              join fetch b.latestFetch f
             where f.fetchStatus = :successFetch
               and f.billPaymentStatus = :pendingPay
               and (f.billStatus = :dueStatus or f.billAmount > 0)
             order by b.billId desc
            """)
    List<Bill> findAllDueBills(
            @Param("successFetch") BillFetch.FetchStatus successFetch,
            @Param("pendingPay") BillFetch.PaymentStatus pendingPay,
            @Param("dueStatus") BillFetch.BillStatus dueStatus);

    @Query("""
            select b
              from Bill b
              join fetch b.latestFetch f
             where b.sourceId = :clientId
               and f.fetchStatus = :successFetch
               and f.billPaymentStatus = :pendingPay
               and (f.billStatus = :dueStatus or f.billAmount > 0)
             order by b.billId desc
            """)
    List<Bill> findDueBillsByClientId(
            @Param("clientId") String clientId,
            @Param("successFetch") BillFetch.FetchStatus successFetch,
            @Param("pendingPay") BillFetch.PaymentStatus pendingPay,
            @Param("dueStatus") BillFetch.BillStatus dueStatus);

    default List<Bill> findDueBills(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return findAllDueBills(BillFetch.FetchStatus.SUCCESS, BillFetch.PaymentStatus.PENDING, BillFetch.BillStatus.DUE);
        }
        return findDueBillsByClientId(clientId, BillFetch.FetchStatus.SUCCESS, BillFetch.PaymentStatus.PENDING, BillFetch.BillStatus.DUE);
    }

    @Query("select count(b) from Bill b where b.sourceId = :clientId and b.branchId in :branchIds")
    long countByClientIdAndBranchIdIn(
            @Param("clientId") String clientId,
            @Param("branchIds") Collection<String> branchIds);

    @Query("select count(b) from Bill b where b.latestFetch.fetchStatus = :status")
    long countByFetchStatus(@Param("status") BillFetch.FetchStatus status);

    @Query("select count(b) from Bill b where b.sourceId = :clientId and b.latestFetch.fetchStatus = :fetchStatus and b.latestFetch.billPaymentStatus = :status")
    long countByClientIdAndFetchStatusAndPaymentStatus(@Param("clientId") String clientId,
                                                       @Param("fetchStatus") BillFetch.FetchStatus fetchStatus,
                                                       @Param("status") BillFetch.PaymentStatus status);

    default long countByClientIdAndFetchPaymentStatus(String clientId, BillFetch.PaymentStatus status) {
        return countByClientIdAndFetchStatusAndPaymentStatus(clientId, BillFetch.FetchStatus.SUCCESS, status);
    }

    @Query("""
            select count(b) from Bill b
            where b.sourceId = :clientId
              and b.latestFetch.billStatus = :status
            """)
    long countByClientIdAndFetchStatus(@Param("clientId") String clientId,
                                        @Param("status") BillFetch.BillStatus status);

    @Query("select count(b) from Bill b where b.sourceId = :clientId")
    long countByClientId(@Param("clientId") String clientId);

    @Query("select coalesce(sum(f.billAmount), 0) from Bill b join b.latestFetch f where b.sourceId = :clientId and f.billStatus = :status")
    BigDecimal sumAmountByClientIdAndFetchStatus(@Param("clientId") String clientId,
                                                  @Param("status") BillFetch.BillStatus status);

    @Query("select coalesce(sum(f.billAmount), 0) from Bill b join b.latestFetch f where b.sourceId = :clientId and f.fetchStatus = :fetchStatus and f.billPaymentStatus = :status")
    BigDecimal sumAmountByClientIdAndFetchStatusAndPaymentStatus(@Param("clientId") String clientId,
                                                                 @Param("fetchStatus") BillFetch.FetchStatus fetchStatus,
                                                                 @Param("status") BillFetch.PaymentStatus status);

    default BigDecimal sumAmountByClientIdAndFetchPaymentStatus(String clientId, BillFetch.PaymentStatus status) {
        return sumAmountByClientIdAndFetchStatusAndPaymentStatus(clientId, BillFetch.FetchStatus.SUCCESS, status);
    }

    @Query("select coalesce(sum(f.billAmount), 0) from Bill b join b.latestFetch f where b.sourceId = :clientId")
    BigDecimal sumAmountByClientId(@Param("clientId") String clientId);

    @Query("select b.branchId as branchId, count(b) as billCount from Bill b where b.sourceId = :clientId group by b.branchId")
    List<BranchBillCount> countGroupedByBranch(@Param("clientId") String clientId);

    @Query("select count(b) from Bill b where b.sourceId = :clientId and b.branchId = :branchId")
    long countBySourceIdAndBranchId(@Param("clientId") String clientId, @Param("branchId") String branchId);

    @Modifying(flushAutomatically = true)
    @Query("""
            update Bill b
               set b.autoFetchEnabled = :autoFetch,
                   b.autoPayEnabled = :autoPay,
                   b.autoPayEnabledBy = :autoPayEnabledBy
             where b.billId = :billId
               and b.sourceId = :sourceId
            """)
    int updateAutomation(
            @Param("billId") String billId,
            @Param("sourceId") String sourceId,
            @Param("autoFetch") boolean autoFetch,
            @Param("autoPay") boolean autoPay,
            @Param("autoPayEnabledBy") String autoPayEnabledBy);

    default int updateAutomation(String billId, String sourceId, boolean autoFetch, boolean autoPay) {
        return updateAutomation(billId, sourceId, autoFetch, autoPay, null);
    }

    @Modifying(flushAutomatically = true)
    @Query("""
            update Bill b
               set b.latestFetch = :latestFetch,
                   b.operatorId = coalesce(:operatorId, b.operatorId)
             where b.billId = :billId
            """)
    int updateLatestFetch(
            @Param("billId") String billId,
            @Param("latestFetch") BillFetch latestFetch,
            @Param("operatorId") String operatorId);

    @Modifying(flushAutomatically = true)
    @Query("update Bill b set b.nextFetchOn = :nextFetchOn where b.billId = :billId")
    int updateNextFetchOn(@Param("billId") String billId, @Param("nextFetchOn") LocalDate nextFetchOn);

    @Modifying(flushAutomatically = true)
    @Query("""
            update Bill b
               set b.nextFetchOn = :deferUntil
             where b.billId = :billId
               and b.autoFetchEnabled = true
               and (b.nextFetchOn is null or b.nextFetchOn <= :today)
            """)
    int claimForAutoFetch(
            @Param("billId") String billId,
            @Param("today") LocalDate today,
            @Param("deferUntil") LocalDate deferUntil);

    /**
     * Autofetch is on and the next fetch day has arrived. A permanently failed latest fetch stays out.
     * Explicit {@code nulls first} ensures never-scheduled bills sort ahead of dated bills on PostgreSQL.
     */
    @Query("""
            select b.billId from Bill b
            where b.autoFetchEnabled = true
              and (b.nextFetchOn is null or b.nextFetchOn <= :today)
              and (b.latestFetch is null
                   or b.latestFetch.billStatus <> :permanentBill
                   or b.latestFetch.fetchStatus <> :failedFetch)
            order by b.nextFetchOn asc nulls first, b.billId asc
            """)
    List<String> findReadyForAutoFetch(
            @Param("today") LocalDate today,
            @Param("permanentBill") BillFetch.BillStatus permanentBill,
            @Param("failedFetch") BillFetch.FetchStatus failedFetch,
            Pageable pageable);

    @Modifying(flushAutomatically = true)
    @Query("update Bill b set b.operatorId = :operatorId where b.billId = :billId and (b.operatorId is null or b.operatorId = '')")
    int backfillOperatorId(@Param("billId") String billId, @Param("operatorId") String operatorId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Bill b set b.latestFetch = null where b.billId in :billIds")
    int clearLatestFetchByBillIdIn(@Param("billIds") Collection<String> billIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Bill b where b.billId in :billIds")
    int deleteByBillIdIn(@Param("billIds") Collection<String> billIds);

    interface BranchBillCount {
        String getBranchId();
        long getBillCount();
    }
}
