package com.b2bfintech.billing.repository;

import com.b2bfintech.billing.entity.BillPayment;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Spring Data JPA repository for {@link BillPayment} with eager {@code billFetch} join-fetching,
 * pointed column updates, and SQL-level status aggregations.
 */
public interface BillPaymentRepository extends JpaRepository<BillPayment, UUID> {

    @Override
    @EntityGraph(attributePaths = "billFetch")
    List<BillPayment> findAllById(Iterable<UUID> ids);

    @EntityGraph(attributePaths = "billFetch")
    Optional<BillPayment> findByBillFetchBillFetchId(UUID billFetchId);

    @Query("select p from BillPayment p join fetch p.billFetch order by p.corpPaymentOn desc")
    List<BillPayment> findAllNewestFirst();

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where p.billPaidOn is not null and p.verified = false
            order by p.billPaidOn asc
            """)
    List<BillPayment> findAwaitingVerification();

    long countByVerifiedFalse();

    @Query("""
            select new com.b2bfintech.billing.repository.BillPaymentRow(
                p.id,
                p.billFetch.billFetchId,
                p.billId,
                p.operatorName,
                p.consumerId,
                p.billFetchedOn,
                p.billAmount,
                p.corpPaymentOn,
                p.corpId,
                p.corpName,
                p.corpPaidUserId,
                p.corpPaymentStatus,
                p.billAssignedTo,
                p.billAssignedToId,
                p.billAssignedToName,
                p.billAssignedToStatus,
                p.billAssignedOn,
                p.billPaidOn,
                p.transactionReferenceNumber,
                p.bbpsExternalReference,
                p.paymentProof,
                p.verifiedBy,
                p.verifiedById,
                p.verifiedOn,
                p.verified
            )
            from BillPayment p
            order by p.corpPaymentOn desc
            """)
    List<BillPaymentRow> findAllTableRowsNewestFirst();

    @Query("select p from BillPayment p join fetch p.billFetch where p.billFetch.billId = :billId order by p.corpPaymentOn desc")
    List<BillPayment> findByBillIdOrderByCreatedAtDesc(@Param("billId") String billId);

    @Query("select p from BillPayment p join fetch p.billFetch where p.corpId = :corpId order by p.corpPaymentOn desc")
    List<BillPayment> findByClientIdOrderByCreatedAtDesc(@Param("corpId") String corpId);

    @Query("select p from BillPayment p join fetch p.billFetch where p.corpId in :corpIds order by p.corpPaymentOn desc")
    List<BillPayment> findByCorpIdInOrderByCorpPaymentOnDesc(@Param("corpIds") Collection<String> corpIds);

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where p.corpId in :corpIds
              and p.corpPaymentOn >= :from and p.corpPaymentOn < :to
            order by p.corpPaymentOn desc
            """)
    List<BillPayment> findByCorpIdInAndCorpPaymentOnBetween(
            @Param("corpIds") Collection<String> corpIds,
            @Param("from") Instant from,
            @Param("to") Instant to);

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where p.billAssignedTo = :assignedTo
              and p.billAssignedToId = :assignedToId
            order by p.billAssignedOn desc
            """)
    List<BillPayment> findByBillAssignedToAndBillAssignedToIdOrderByBillAssignedOnDesc(
            @Param("assignedTo") BillPayment.AssignedTo assignedTo,
            @Param("assignedToId") String assignedToId);

    @Query("select p from BillPayment p join fetch p.billFetch where p.billAssignedTo = :assignedTo")
    List<BillPayment> findByBillAssignedTo(@Param("assignedTo") BillPayment.AssignedTo assignedTo);

    default List<BillPayment> findAssignedToVendor(String vendorId) {
        return findByBillAssignedToAndBillAssignedToIdOrderByBillAssignedOnDesc(
                BillPayment.AssignedTo.VENDOR, vendorId);
    }

    default List<BillPayment> findAllWithVendors() {
        return findByBillAssignedTo(BillPayment.AssignedTo.VENDOR);
    }

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where p.corpId = :corpId and p.corpPaymentOn between :from and :to
            order by p.corpPaymentOn desc
            """)
    List<BillPayment> findByClientIdAndClientPaidAtBetweenOrderByClientPaidAtDesc(
            @Param("corpId") String corpId, @Param("from") Instant from, @Param("to") Instant to);

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where p.corpPaymentOn >= :from and p.corpPaymentOn < :to
            """)
    List<BillPayment> findRaisedBetween(@Param("from") Instant from, @Param("to") Instant to);

    /** Bills settled with the biller in the window: Paytrix paid, or a vendor payment Paytrix verified. */
    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where (p.billAssignedTo = :paytrix and p.billPaidOn >= :from and p.billPaidOn < :to)
               or (p.billAssignedTo = :vendor and p.verified = true
                   and p.verifiedOn >= :from and p.verifiedOn < :to)
            """)
    List<BillPayment> findSettledBetween(
            @Param("paytrix") BillPayment.AssignedTo paytrix,
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("from") Instant from,
            @Param("to") Instant to);

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where p.billAssignedTo = :vendor
              and p.billAssignedOn >= :from and p.billAssignedOn < :to
            """)
    List<BillPayment> findAssignedToVendorsBetween(
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("from") Instant from,
            @Param("to") Instant to);

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where p.billAssignedTo = :vendor
              and p.billPaidOn is not null
              and p.billPaidOn >= :from and p.billPaidOn < :to
            """)
    List<BillPayment> findVendorPaidBetween(
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("from") Instant from,
            @Param("to") Instant to);

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where p.billAssignedTo = :vendor
              and p.billAssignedToId = :vendorId
              and p.billPaidOn is not null
              and p.billPaidOn >= :from and p.billPaidOn < :to
            order by p.billPaidOn desc
            """)
    List<BillPayment> findPaidByVendorBetween(
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("vendorId") String vendorId,
            @Param("from") Instant from,
            @Param("to") Instant to);

    /** Vendor-held bills the vendor has paid and Paytrix has verified, by the date the vendor paid. */
    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where p.billAssignedTo = :assignedTo
              and p.verified = true
              and p.billPaidOn is not null
              and p.billPaidOn >= :from
              and p.billPaidOn < :to
            order by p.billPaidOn desc
            """)
    List<BillPayment> findVerifiedVendorPaidByPaidOn(
            @Param("assignedTo") BillPayment.AssignedTo assignedTo,
            @Param("from") Instant from,
            @Param("to") Instant to);

    default List<BillPayment> findByClientIdAndCreatedAtBetweenOrderByCreatedAtDesc(String corpId, Instant from, Instant to) {
        return findByClientIdAndClientPaidAtBetweenOrderByClientPaidAtDesc(corpId, from, to);
    }

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where (p.billAssignedTo = :vendor and p.verified = false and p.billPaidOn is null)
               or (p.billAssignedTo = :org and p.billPaidOn is null and p.billAssignedToStatus = :pending)
            order by p.corpPaymentOn desc
            """)
    List<BillPayment> findOrgPendingNewestFirst(
            @Param("org") BillPayment.AssignedTo org,
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("pending") BillPayment.AssignedStatus pending);

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where (p.billAssignedTo = :vendor and p.verified = false and p.billPaidOn is not null)
               or (p.billAssignedTo = :org and p.billPaidOn is null and p.billAssignedToStatus = :inProgress)
            order by p.corpPaymentOn desc
            """)
    List<BillPayment> findOrgInProcessNewestFirst(
            @Param("org") BillPayment.AssignedTo org,
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("inProgress") BillPayment.AssignedStatus inProgress);

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where (p.billAssignedTo = :vendor and p.verified = true)
               or (p.billAssignedTo = :org and p.billPaidOn is not null)
            order by p.corpPaymentOn desc
            """)
    List<BillPayment> findOrgPaidNewestFirst(
            @Param("org") BillPayment.AssignedTo org,
            @Param("vendor") BillPayment.AssignedTo vendor);

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where (p.billAssignedTo = :vendor and p.verified = false)
               or (p.billAssignedTo = :org and p.billPaidOn is null)
            order by p.corpPaymentOn desc
            """)
    List<BillPayment> findUnsettledNewestFirst(
            @Param("org") BillPayment.AssignedTo org,
            @Param("vendor") BillPayment.AssignedTo vendor);

    default List<BillPayment> findByOrgStatusInOrderByCreatedAtDesc(Collection<BillPayment.OrgStatus> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            return List.of();
        }
        Set<BillPayment.OrgStatus> wanted = EnumSet.copyOf(statuses);
        if (wanted.size() == 3) {
            return findAllNewestFirst();
        }
        if (wanted.equals(EnumSet.of(BillPayment.OrgStatus.PENDING, BillPayment.OrgStatus.IN_PROCESS))) {
            return findUnsettledNewestFirst(BillPayment.AssignedTo.ORG, BillPayment.AssignedTo.VENDOR);
        }
        if (wanted.size() == 1) {
            BillPayment.OrgStatus only = wanted.iterator().next();
            return switch (only) {
                case PENDING -> findOrgPendingNewestFirst(
                        BillPayment.AssignedTo.ORG, BillPayment.AssignedTo.VENDOR, BillPayment.AssignedStatus.PENDING);
                case IN_PROCESS -> findOrgInProcessNewestFirst(
                        BillPayment.AssignedTo.ORG, BillPayment.AssignedTo.VENDOR, BillPayment.AssignedStatus.IN_PROGRESS);
                case PAID -> findOrgPaidNewestFirst(BillPayment.AssignedTo.ORG, BillPayment.AssignedTo.VENDOR);
            };
        }
        return findAllNewestFirst().stream().filter(p -> wanted.contains(p.getOrgStatus())).toList();
    }

    default List<BillPayment> findByAssignedVendorClientIdAndOrgStatusInOrderByAssignedAtDesc(
            String vendorId, Collection<BillPayment.OrgStatus> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            return List.of();
        }
        Set<BillPayment.OrgStatus> wanted = EnumSet.copyOf(statuses);
        List<BillPayment> rows = findAssignedToVendor(vendorId);
        if (wanted.size() == 3) {
            return rows;
        }
        return rows.stream().filter(p -> wanted.contains(p.getOrgStatus())).toList();
    }

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where p.billAssignedTo = :vendor
              and p.verified = false
              and p.billPaidOn is null
              and p.billAssignedToStatus = :assignedStatus
            order by p.billAssignedOn asc
            """)
    List<BillPayment> findVendorByAssignedStatus(
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("assignedStatus") BillPayment.AssignedStatus assignedStatus);

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where p.billAssignedTo = :vendor
              and p.verified = false
              and p.billPaidOn is not null
            order by p.billPaidOn asc
            """)
    List<BillPayment> findVendorMarkedPaidAsc(@Param("vendor") BillPayment.AssignedTo vendor);

    @Query("""
            select p from BillPayment p
            join fetch p.billFetch
            where p.billAssignedTo = :vendor
              and p.verified = true
            order by p.verifiedOn asc
            """)
    List<BillPayment> findVendorVerifiedAsc(@Param("vendor") BillPayment.AssignedTo vendor);

    default List<BillPayment> findByVendorStageOrderByVendorMarkedPaidAtAsc(BillPayment.VendorStage stage) {
        if (stage == null) {
            return List.of();
        }
        return switch (stage) {
            case ASSIGNED -> findVendorByAssignedStatus(BillPayment.AssignedTo.VENDOR, BillPayment.AssignedStatus.PENDING);
            case IN_PROGRESS -> findVendorByAssignedStatus(BillPayment.AssignedTo.VENDOR, BillPayment.AssignedStatus.IN_PROGRESS);
            case VENDOR_PAID -> findVendorMarkedPaidAsc(BillPayment.AssignedTo.VENDOR);
            case VERIFIED -> findVendorVerifiedAsc(BillPayment.AssignedTo.VENDOR);
        };
    }

    default List<BillPayment> findByVendorStageOrderByBbpsVerifiedAtAsc(BillPayment.VendorStage stage) {
        if (stage == null) {
            return List.of();
        }
        return switch (stage) {
            case ASSIGNED -> findVendorByAssignedStatus(BillPayment.AssignedTo.VENDOR, BillPayment.AssignedStatus.PENDING);
            case IN_PROGRESS -> findVendorByAssignedStatus(BillPayment.AssignedTo.VENDOR, BillPayment.AssignedStatus.IN_PROGRESS);
            case VENDOR_PAID -> findVendorMarkedPaidAsc(BillPayment.AssignedTo.VENDOR);
            case VERIFIED -> findVendorVerifiedAsc(BillPayment.AssignedTo.VENDOR);
        };
    }

    @Query("""
            select count(p)
              from BillPayment p
             where p.billAssignedTo = :vendor
               and p.billAssignedToId = :vendorId
               and p.verified = false
               and p.billPaidOn is null
            """)
    long countWaitingWithVendor(
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("vendorId") String vendorId);

    default long countWaitingWithVendor(String vendorId) {
        return countWaitingWithVendor(BillPayment.AssignedTo.VENDOR, vendorId);
    }

    @Query("""
            select count(p)
              from BillPayment p, com.b2bfintech.billing.entity.Bill b
             where p.billId = b.billId
               and p.corpId = :corpId
               and ((p.billAssignedTo = :vendor and p.verified = false)
                    or (p.billAssignedTo = :org and p.billPaidOn is null))
            """)
    long countUnsettledForCorporate(
            @Param("corpId") String corpId,
            @Param("org") BillPayment.AssignedTo org,
            @Param("vendor") BillPayment.AssignedTo vendor);

    @Query("""
            select count(p)
              from BillPayment p, com.b2bfintech.billing.entity.Bill b
             where p.billId = b.billId
               and p.corpId = :corpId
               and b.branchId in :branchIds
               and ((p.billAssignedTo = :vendor and p.verified = false)
                    or (p.billAssignedTo = :org and p.billPaidOn is null))
            """)
    long countUnsettledForCorporateBranches(
            @Param("corpId") String corpId,
            @Param("branchIds") Collection<String> branchIds,
            @Param("org") BillPayment.AssignedTo org,
            @Param("vendor") BillPayment.AssignedTo vendor);

    default long countUnsettledForCorporate(String corpId) {
        return countUnsettledForCorporate(corpId, BillPayment.AssignedTo.ORG, BillPayment.AssignedTo.VENDOR);
    }

    default long countUnsettledForCorporateBranches(String corpId, Collection<String> branchIds) {
        if (branchIds == null || branchIds.isEmpty()) {
            return 0L;
        }
        return countUnsettledForCorporateBranches(
                corpId, branchIds, BillPayment.AssignedTo.ORG, BillPayment.AssignedTo.VENDOR);
    }

    @Query("""
            select count(p) from BillPayment p
            where (p.billAssignedTo = :vendor and p.verified = false and p.billPaidOn is null)
               or (p.billAssignedTo = :org and p.billPaidOn is null and p.billAssignedToStatus = :pending)
            """)
    long countOrgPending(
            @Param("org") BillPayment.AssignedTo org,
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("pending") BillPayment.AssignedStatus pending);

    @Query("""
            select count(p) from BillPayment p
            where (p.billAssignedTo = :vendor and p.verified = false and p.billPaidOn is not null)
               or (p.billAssignedTo = :org and p.billPaidOn is null and p.billAssignedToStatus = :inProgress)
            """)
    long countOrgInProcess(
            @Param("org") BillPayment.AssignedTo org,
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("inProgress") BillPayment.AssignedStatus inProgress);

    @Query("""
            select count(p) from BillPayment p
            where (p.billAssignedTo = :vendor and p.verified = true)
               or (p.billAssignedTo = :org and p.billPaidOn is not null)
            """)
    long countOrgPaid(
            @Param("org") BillPayment.AssignedTo org,
            @Param("vendor") BillPayment.AssignedTo vendor);

    default long countByOrgStatus(BillPayment.OrgStatus status) {
        return switch (status) {
            case PENDING -> countOrgPending(
                    BillPayment.AssignedTo.ORG, BillPayment.AssignedTo.VENDOR, BillPayment.AssignedStatus.PENDING);
            case IN_PROCESS -> countOrgInProcess(
                    BillPayment.AssignedTo.ORG, BillPayment.AssignedTo.VENDOR, BillPayment.AssignedStatus.IN_PROGRESS);
            case PAID -> countOrgPaid(BillPayment.AssignedTo.ORG, BillPayment.AssignedTo.VENDOR);
        };
    }

    @Query("""
            select coalesce(sum(p.billAmount), 0) from BillPayment p
            where (p.billAssignedTo = :vendor and p.verified = false and p.billPaidOn is null)
               or (p.billAssignedTo = :org and p.billPaidOn is null and p.billAssignedToStatus = :pending)
            """)
    BigDecimal sumOrgPending(
            @Param("org") BillPayment.AssignedTo org,
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("pending") BillPayment.AssignedStatus pending);

    @Query("""
            select coalesce(sum(p.billAmount), 0) from BillPayment p
            where (p.billAssignedTo = :vendor and p.verified = false and p.billPaidOn is not null)
               or (p.billAssignedTo = :org and p.billPaidOn is null and p.billAssignedToStatus = :inProgress)
            """)
    BigDecimal sumOrgInProcess(
            @Param("org") BillPayment.AssignedTo org,
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("inProgress") BillPayment.AssignedStatus inProgress);

    @Query("""
            select coalesce(sum(p.billAmount), 0) from BillPayment p
            where (p.billAssignedTo = :vendor and p.verified = true)
               or (p.billAssignedTo = :org and p.billPaidOn is not null)
            """)
    BigDecimal sumOrgPaid(
            @Param("org") BillPayment.AssignedTo org,
            @Param("vendor") BillPayment.AssignedTo vendor);

    default BigDecimal sumAmountByOrgStatus(BillPayment.OrgStatus status) {
        return switch (status) {
            case PENDING -> sumOrgPending(
                    BillPayment.AssignedTo.ORG, BillPayment.AssignedTo.VENDOR, BillPayment.AssignedStatus.PENDING);
            case IN_PROCESS -> sumOrgInProcess(
                    BillPayment.AssignedTo.ORG, BillPayment.AssignedTo.VENDOR, BillPayment.AssignedStatus.IN_PROGRESS);
            case PAID -> sumOrgPaid(BillPayment.AssignedTo.ORG, BillPayment.AssignedTo.VENDOR);
        };
    }

    @Query("select p.id from BillPayment p where p.corpId = :corpId")
    List<UUID> findIdsByCorpId(@Param("corpId") String corpId);

    @Query("select p.id from BillPayment p where p.billId in :billIds")
    List<UUID> findIdsByBillIdIn(@Param("billIds") Collection<String> billIds);

    @Query("select p.id from BillPayment p where p.billFetch.billFetchId in :fetchIds")
    List<UUID> findIdsByBillFetchIdIn(@Param("fetchIds") Collection<UUID> fetchIds);

    @Modifying(flushAutomatically = true)
    @Query("""
            update BillPayment p
               set p.billAssignedToStatus = :inProgress
             where p.id = :id
               and p.billAssignedTo = :org
               and p.billAssignedToStatus = :pending
               and p.billPaidOn is null
            """)
    int markOrgPickedUp(
            @Param("id") UUID id,
            @Param("org") BillPayment.AssignedTo org,
            @Param("pending") BillPayment.AssignedStatus pending,
            @Param("inProgress") BillPayment.AssignedStatus inProgress);

    default int markOrgPickedUp(UUID id) {
        return markOrgPickedUp(
                id, BillPayment.AssignedTo.ORG, BillPayment.AssignedStatus.PENDING, BillPayment.AssignedStatus.IN_PROGRESS);
    }

    @Modifying(flushAutomatically = true)
    @Query("""
            update BillPayment p
               set p.billAssignedToStatus = :pending
             where p.id = :id
               and p.billAssignedTo = :org
               and p.billAssignedToStatus = :inProgress
               and p.billPaidOn is null
            """)
    int markOrgFailed(
            @Param("id") UUID id,
            @Param("org") BillPayment.AssignedTo org,
            @Param("inProgress") BillPayment.AssignedStatus inProgress,
            @Param("pending") BillPayment.AssignedStatus pending);

    default int markOrgFailed(UUID id) {
        return markOrgFailed(
                id, BillPayment.AssignedTo.ORG, BillPayment.AssignedStatus.IN_PROGRESS, BillPayment.AssignedStatus.PENDING);
    }

    @Modifying(flushAutomatically = true)
    @Query("""
            update BillPayment p
               set p.billPaidOn = :paidOn,
                   p.bbpsExternalReference = :bbpsRef,
                   p.transactionReferenceNumber = :txnRef
             where p.id = :id
               and p.billAssignedTo = :org
               and p.billAssignedToStatus = :inProgress
               and p.billPaidOn is null
            """)
    int markOrgPaid(
            @Param("id") UUID id,
            @Param("paidOn") Instant paidOn,
            @Param("bbpsRef") String bbpsRef,
            @Param("txnRef") String txnRef,
            @Param("org") BillPayment.AssignedTo org,
            @Param("inProgress") BillPayment.AssignedStatus inProgress);

    default int markOrgPaid(UUID id, Instant paidOn, String bbpsRef, String txnRef) {
        return markOrgPaid(
                id, paidOn, bbpsRef, txnRef, BillPayment.AssignedTo.ORG, BillPayment.AssignedStatus.IN_PROGRESS);
    }

    @Modifying(flushAutomatically = true)
    @Query("""
            update BillPayment p
               set p.billAssignedToStatus = :inProgress
             where p.id = :id
               and p.billAssignedTo = :vendor
               and p.billAssignedToId = :vendorId
               and p.billAssignedToStatus = :pending
               and p.billPaidOn is null
               and p.verified = false
            """)
    int markVendorInProgress(
            @Param("id") UUID id,
            @Param("vendorId") String vendorId,
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("pending") BillPayment.AssignedStatus pending,
            @Param("inProgress") BillPayment.AssignedStatus inProgress);

    default int markVendorInProgress(UUID id, String vendorId) {
        return markVendorInProgress(
                id, vendorId, BillPayment.AssignedTo.VENDOR,
                BillPayment.AssignedStatus.PENDING, BillPayment.AssignedStatus.IN_PROGRESS);
    }

    @Modifying(flushAutomatically = true)
    @Query("""
            update BillPayment p
               set p.billPaidOn = :paidOn,
                   p.transactionReferenceNumber = :txnRef,
                   p.bbpsExternalReference = :bbpsRef,
                   p.paymentProof = coalesce(:proof, p.paymentProof)
             where p.id = :id
               and p.billAssignedTo = :vendor
               and p.billAssignedToId = :vendorId
               and p.billAssignedToStatus = :inProgress
               and p.billPaidOn is null
               and p.verified = false
            """)
    int markVendorPaid(
            @Param("id") UUID id,
            @Param("vendorId") String vendorId,
            @Param("paidOn") Instant paidOn,
            @Param("txnRef") String txnRef,
            @Param("bbpsRef") String bbpsRef,
            @Param("proof") String proof,
            @Param("vendor") BillPayment.AssignedTo vendor,
            @Param("inProgress") BillPayment.AssignedStatus inProgress);

    default int markVendorPaid(UUID id, String vendorId, Instant paidOn, String txnRef, String bbpsRef, String proof) {
        return markVendorPaid(
                id, vendorId, paidOn, txnRef, bbpsRef, proof,
                BillPayment.AssignedTo.VENDOR, BillPayment.AssignedStatus.IN_PROGRESS);
    }

    @Modifying(flushAutomatically = true)
    @Query("""
            update BillPayment p
               set p.billAssignedTo = :to,
                   p.billAssignedToId = :toId,
                   p.billAssignedToName = :toName,
                   p.billAssignedToStatus = :pending,
                   p.billAssignedOn = :when
             where p.id = :id
               and p.billPaidOn is null
               and p.verified = false
            """)
    int assignPayment(
            @Param("id") UUID id,
            @Param("to") BillPayment.AssignedTo to,
            @Param("toId") String toId,
            @Param("toName") String toName,
            @Param("when") Instant when,
            @Param("pending") BillPayment.AssignedStatus pending);

    default int assignPayment(UUID id, BillPayment.AssignedTo to, String toId, String toName, Instant when) {
        return assignPayment(id, to, toId, toName, when, BillPayment.AssignedStatus.PENDING);
    }

    @Modifying(flushAutomatically = true)
    @Query("""
            update BillPayment p
               set p.verified = true,
                   p.verifiedOn = :verifiedOn,
                   p.verifiedById = :verifiedById,
                   p.verifiedBy = :verifiedBy
             where p.id = :id
               and p.verified = false
               and p.billPaidOn is not null
            """)
    int markVerified(
            @Param("id") UUID id,
            @Param("verifiedOn") Instant verifiedOn,
            @Param("verifiedById") String verifiedById,
            @Param("verifiedBy") String verifiedBy);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BillPayment p where p.id in :ids")
    int deleteByIdIn(@Param("ids") Collection<UUID> ids);
}
