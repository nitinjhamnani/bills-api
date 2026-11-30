package com.b2bfintech.billing.repository;

import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillFetch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface BillFetchRepository extends JpaRepository<BillFetch, UUID> {

    @Query("""
            select f from Bill b join b.latestFetch f
            where b.sourceType = :sourceType
              and b.sourceId = :sourceId
              and f.billPaymentStatus = :paymentStatus
              and f.fetchStatus = :fetchStatus
              and f.billAmount > 0
            order by f.fetchedOn desc
            """)
    List<BillFetch> findLatestBySource(
            @Param("sourceType") Bill.SourceType sourceType,
            @Param("sourceId") String sourceId,
            @Param("paymentStatus") BillFetch.PaymentStatus paymentStatus,
            @Param("fetchStatus") BillFetch.FetchStatus fetchStatus);

    @Query("""
            select f from Bill b join b.latestFetch f
            where b.sourceType = :sourceType
              and b.sourceId = :sourceId
              and b.branchId in :branchIds
              and f.billPaymentStatus = :paymentStatus
              and f.fetchStatus = :fetchStatus
              and f.billAmount > 0
            order by f.fetchedOn desc
            """)
    List<BillFetch> findLatestBySourceAndBranchIdIn(
            @Param("sourceType") Bill.SourceType sourceType,
            @Param("sourceId") String sourceId,
            @Param("branchIds") Collection<String> branchIds,
            @Param("paymentStatus") BillFetch.PaymentStatus paymentStatus,
            @Param("fetchStatus") BillFetch.FetchStatus fetchStatus);

    /** Each bill's latest fetch that is still waiting for the corporate to pay. */
    default List<BillFetch> findDues(String corpId) {
        return findLatestBySource(Bill.SourceType.CORP, corpId,
                BillFetch.PaymentStatus.PENDING, BillFetch.FetchStatus.SUCCESS);
    }

    default List<BillFetch> findDuesByBranches(String corpId, Collection<String> branchIds) {
        if (branchIds == null || branchIds.isEmpty()) {
            return List.of();
        }
        return findLatestBySourceAndBranchIdIn(
                Bill.SourceType.CORP, corpId, branchIds,
                BillFetch.PaymentStatus.PENDING, BillFetch.FetchStatus.SUCCESS);
    }

    @Query("""
            select count(f) from Bill b join b.latestFetch f
            where b.sourceType = :sourceType
              and b.sourceId = :sourceId
              and f.billPaymentStatus = :paymentStatus
              and f.fetchStatus = :fetchStatus
              and f.billAmount > 0
            """)
    long countLatestBySource(
            @Param("sourceType") Bill.SourceType sourceType,
            @Param("sourceId") String sourceId,
            @Param("paymentStatus") BillFetch.PaymentStatus paymentStatus,
            @Param("fetchStatus") BillFetch.FetchStatus fetchStatus);

    @Query("""
            select count(f) from Bill b join b.latestFetch f
            where b.sourceType = :sourceType
              and b.sourceId = :sourceId
              and b.branchId in :branchIds
              and f.billPaymentStatus = :paymentStatus
              and f.fetchStatus = :fetchStatus
              and f.billAmount > 0
            """)
    long countLatestBySourceAndBranchIdIn(
            @Param("sourceType") Bill.SourceType sourceType,
            @Param("sourceId") String sourceId,
            @Param("branchIds") Collection<String> branchIds,
            @Param("paymentStatus") BillFetch.PaymentStatus paymentStatus,
            @Param("fetchStatus") BillFetch.FetchStatus fetchStatus);

    default long countDues(String corpId) {
        return countLatestBySource(Bill.SourceType.CORP, corpId,
                BillFetch.PaymentStatus.PENDING, BillFetch.FetchStatus.SUCCESS);
    }

    default long countDuesByBranches(String corpId, Collection<String> branchIds) {
        if (branchIds == null || branchIds.isEmpty()) {
            return 0L;
        }
        return countLatestBySourceAndBranchIdIn(
                Bill.SourceType.CORP, corpId, branchIds,
                BillFetch.PaymentStatus.PENDING, BillFetch.FetchStatus.SUCCESS);
    }

    @Query("select f.billFetchId from BillFetch f where f.billId in :billIds")
    List<UUID> findIdsByBillIdIn(@Param("billIds") Collection<String> billIds);

    @Modifying(flushAutomatically = true)
    @Query("""
            update BillFetch f
               set f.billPaymentStatus = :paidStatus
             where f.billFetchId = :fetchId
               and f.billPaymentStatus = :pendingStatus
            """)
    int claimForPayment(
            @Param("fetchId") UUID fetchId,
            @Param("pendingStatus") BillFetch.PaymentStatus pendingStatus,
            @Param("paidStatus") BillFetch.PaymentStatus paidStatus);

    default int claimForPayment(UUID fetchId) {
        return claimForPayment(fetchId, BillFetch.PaymentStatus.PENDING, BillFetch.PaymentStatus.PAID);
    }

    @Modifying(flushAutomatically = true)
    @Query("""
            update BillFetch f
               set f.billStatus = :paidBillStatus,
                   f.billPaymentStatus = :paidPaymentStatus
             where f.billFetchId = :fetchId
            """)
    int markSettledPaid(
            @Param("fetchId") UUID fetchId,
            @Param("paidBillStatus") BillFetch.BillStatus paidBillStatus,
            @Param("paidPaymentStatus") BillFetch.PaymentStatus paidPaymentStatus);

    default int markSettledPaid(UUID fetchId) {
        return markSettledPaid(fetchId, BillFetch.BillStatus.PAID, BillFetch.PaymentStatus.PAID);
    }

    /** An unpaid fetch with no bill payment, closed because a later cycle replaced it. */
    @Modifying(flushAutomatically = true)
    @Query("""
            update BillFetch f
               set f.billStatus = :unsettledBill,
                   f.billPaymentStatus = :unsettledPayment
             where f.billFetchId = :fetchId
               and f.fetchStatus = :success
               and f.billPaymentStatus = :pending
               and f.billAmount > 0
               and not exists (
                    select p.id from BillPayment p
                    where p.billFetch.billFetchId = :fetchId)
            """)
    int markUnsettled(
            @Param("fetchId") UUID fetchId,
            @Param("unsettledBill") BillFetch.BillStatus unsettledBill,
            @Param("unsettledPayment") BillFetch.PaymentStatus unsettledPayment,
            @Param("success") BillFetch.FetchStatus success,
            @Param("pending") BillFetch.PaymentStatus pending);

    default int markUnsettled(UUID fetchId) {
        return markUnsettled(
                fetchId,
                BillFetch.BillStatus.UNSETTLED,
                BillFetch.PaymentStatus.UNSETTLED,
                BillFetch.FetchStatus.SUCCESS,
                BillFetch.PaymentStatus.PENDING);
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BillFetch f where f.billId in :billIds")
    int deleteByBillIdIn(@Param("billIds") Collection<String> billIds);
}
