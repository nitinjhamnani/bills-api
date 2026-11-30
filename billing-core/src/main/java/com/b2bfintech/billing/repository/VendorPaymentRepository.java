package com.b2bfintech.billing.repository;

import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.entity.VendorPayment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VendorPaymentRepository extends JpaRepository<VendorPayment, UUID> {
    Optional<VendorPayment> findByBillPaymentId(UUID billPaymentId);

    List<VendorPayment> findByBillPaymentIdIn(Collection<UUID> billPaymentIds);

    List<VendorPayment> findByPaymentStatus(VendorPayment.PaymentStatus paymentStatus);

    @Query("""
            select p
              from BillPayment p
              join fetch p.billFetch
             where p.billAssignedTo = :vendorType
               and p.verified = true
               and exists (
                   select 1 from VendorPayment vp
                    where vp.billPaymentId = p.id
                      and vp.paymentStatus = :pendingStatus
               )
             order by p.verifiedOn asc
            """)
    List<BillPayment> findAwaitingReimbursementPayments(
            @Param("vendorType") BillPayment.AssignedTo vendorType,
            @Param("pendingStatus") VendorPayment.PaymentStatus pendingStatus);

    default List<BillPayment> findAwaitingReimbursementPayments() {
        return findAwaitingReimbursementPayments(
                BillPayment.AssignedTo.VENDOR, VendorPayment.PaymentStatus.PENDING);
    }

    @Query("""
            select p
              from BillPayment p
              join fetch p.billFetch
             where p.billAssignedTo = :vendorType
               and p.verified = true
               and p.verifiedOn >= :from
               and p.verifiedOn < :to
               and exists (
                   select 1 from VendorPayment vp
                    where vp.billPaymentId = p.id
                      and vp.paymentStatus = :pendingStatus
               )
             order by p.verifiedOn asc
            """)
    List<BillPayment> findAwaitingReimbursementInWindow(
            @Param("vendorType") BillPayment.AssignedTo vendorType,
            @Param("pendingStatus") VendorPayment.PaymentStatus pendingStatus,
            @Param("from") Instant from,
            @Param("to") Instant to);

    @Query("""
            select p
              from BillPayment p
              join fetch p.billFetch
             where p.billAssignedTo = :vendorType
               and p.billAssignedToId = :vendorId
               and p.verified = true
               and p.verifiedOn >= :from
               and p.verifiedOn < :to
               and exists (
                   select 1 from VendorPayment vp
                    where vp.billPaymentId = p.id
                      and vp.paymentStatus = :pendingStatus
               )
             order by p.verifiedOn asc
            """)
    List<BillPayment> findAwaitingReimbursementByVendorInWindow(
            @Param("vendorType") BillPayment.AssignedTo vendorType,
            @Param("vendorId") String vendorId,
            @Param("pendingStatus") VendorPayment.PaymentStatus pendingStatus,
            @Param("from") Instant from,
            @Param("to") Instant to);

    default List<BillPayment> findAwaitingReimbursementPayments(String vendorId, Instant from, Instant to) {
        if (vendorId == null || vendorId.isBlank()) {
            return findAwaitingReimbursementInWindow(
                    BillPayment.AssignedTo.VENDOR, VendorPayment.PaymentStatus.PENDING, from, to);
        }
        return findAwaitingReimbursementByVendorInWindow(
                BillPayment.AssignedTo.VENDOR, vendorId, VendorPayment.PaymentStatus.PENDING, from, to);
    }

    @Query("""
            select vp
              from VendorPayment vp, BillPayment p
             where vp.billPaymentId = p.id
               and vp.paymentStatus = :paidStatus
               and vp.commissionReceived = false
               and vp.commissionPercent is not null
               and p.billAssignedTo = :vendorType
               and vp.paymentMadeOn >= :from
               and vp.paymentMadeOn < :to
             order by vp.paymentMadeOn asc
            """)
    List<VendorPayment> findOpenCommissionAllVendorsInWindow(
            @Param("paidStatus") VendorPayment.PaymentStatus paidStatus,
            @Param("vendorType") BillPayment.AssignedTo vendorType,
            @Param("from") Instant from,
            @Param("to") Instant to);

    @Query("""
            select vp
              from VendorPayment vp, BillPayment p
             where vp.billPaymentId = p.id
               and vp.paymentStatus = :paidStatus
               and vp.commissionReceived = false
               and vp.commissionPercent is not null
               and p.billAssignedTo = :vendorType
               and p.billAssignedToId = :vendorId
               and vp.paymentMadeOn >= :from
               and vp.paymentMadeOn < :to
             order by vp.paymentMadeOn asc
            """)
    List<VendorPayment> findOpenCommissionByVendorInWindow(
            @Param("paidStatus") VendorPayment.PaymentStatus paidStatus,
            @Param("vendorType") BillPayment.AssignedTo vendorType,
            @Param("vendorId") String vendorId,
            @Param("from") Instant from,
            @Param("to") Instant to);

    default List<VendorPayment> findOpenCommissionInWindow(String vendorId, Instant from, Instant to) {
        if (vendorId == null || vendorId.isBlank()) {
            return findOpenCommissionAllVendorsInWindow(
                    VendorPayment.PaymentStatus.PAID, BillPayment.AssignedTo.VENDOR, from, to);
        }
        return findOpenCommissionByVendorInWindow(
                VendorPayment.PaymentStatus.PAID, BillPayment.AssignedTo.VENDOR, vendorId, from, to);
    }

    @Query("""
            select vp
              from VendorPayment vp, BillPayment p
             where vp.billPaymentId = p.id
               and vp.paymentStatus = :paidStatus
               and p.billAssignedTo = :vendorType
            """)
    List<VendorPayment> findPaidAllVendors(
            @Param("paidStatus") VendorPayment.PaymentStatus paidStatus,
            @Param("vendorType") BillPayment.AssignedTo vendorType);

    @Query("""
            select vp
              from VendorPayment vp, BillPayment p
             where vp.billPaymentId = p.id
               and vp.paymentStatus = :paidStatus
               and p.billAssignedTo = :vendorType
               and p.billAssignedToId = :vendorId
            """)
    List<VendorPayment> findPaidByVendor(
            @Param("paidStatus") VendorPayment.PaymentStatus paidStatus,
            @Param("vendorType") BillPayment.AssignedTo vendorType,
            @Param("vendorId") String vendorId);

    @Query("""
            select vp
              from VendorPayment vp, BillPayment p
             where vp.billPaymentId = p.id
               and vp.paymentStatus = :paidStatus
               and p.billAssignedTo = :vendorType
               and vp.paymentMadeOn >= :from
               and vp.paymentMadeOn < :to
            """)
    List<VendorPayment> findPaidAllVendorsInWindow(
            @Param("paidStatus") VendorPayment.PaymentStatus paidStatus,
            @Param("vendorType") BillPayment.AssignedTo vendorType,
            @Param("from") Instant from,
            @Param("to") Instant to);

    @Query("""
            select vp
              from VendorPayment vp, BillPayment p
             where vp.billPaymentId = p.id
               and vp.paymentStatus = :paidStatus
               and p.billAssignedTo = :vendorType
               and p.billAssignedToId = :vendorId
               and vp.paymentMadeOn >= :from
               and vp.paymentMadeOn < :to
            """)
    List<VendorPayment> findPaidByVendorInWindow(
            @Param("paidStatus") VendorPayment.PaymentStatus paidStatus,
            @Param("vendorType") BillPayment.AssignedTo vendorType,
            @Param("vendorId") String vendorId,
            @Param("from") Instant from,
            @Param("to") Instant to);

    default List<VendorPayment> findPaidFiltered(String vendorId, Instant from, Instant to) {
        boolean hasVendor = vendorId != null && !vendorId.isBlank();
        boolean hasWindow = from != null && to != null;
        if (hasVendor && hasWindow) {
            return findPaidByVendorInWindow(
                    VendorPayment.PaymentStatus.PAID, BillPayment.AssignedTo.VENDOR, vendorId, from, to);
        }
        if (hasVendor) {
            return findPaidByVendor(
                    VendorPayment.PaymentStatus.PAID, BillPayment.AssignedTo.VENDOR, vendorId);
        }
        if (hasWindow) {
            return findPaidAllVendorsInWindow(
                    VendorPayment.PaymentStatus.PAID, BillPayment.AssignedTo.VENDOR, from, to);
        }
        return findPaidAllVendors(VendorPayment.PaymentStatus.PAID, BillPayment.AssignedTo.VENDOR);
    }

    @Query("""
            select count(vp)
              from VendorPayment vp, BillPayment p
             where vp.billPaymentId = p.id
               and vp.paymentStatus = :pendingStatus
               and p.billAssignedTo = :vendorType
               and p.verified = true
            """)
    long countPendingPayables(
            @Param("pendingStatus") VendorPayment.PaymentStatus pendingStatus,
            @Param("vendorType") BillPayment.AssignedTo vendorType);

    default long countPendingPayables() {
        return countPendingPayables(VendorPayment.PaymentStatus.PENDING, BillPayment.AssignedTo.VENDOR);
    }

    @Query("""
            select count(vp)
              from VendorPayment vp, BillPayment p
             where vp.billPaymentId = p.id
               and vp.paymentStatus = :paidStatus
               and vp.commissionReceived = false
               and vp.commissionPercent is not null
            """)
    long countOpenCommissions(@Param("paidStatus") VendorPayment.PaymentStatus paidStatus);

    default long countOpenCommissions() {
        return countOpenCommissions(VendorPayment.PaymentStatus.PAID);
    }

    @Query("""
            select count(vp)
              from VendorPayment vp, BillPayment p
             where vp.billPaymentId = p.id
               and p.billAssignedTo = :vendorType
               and p.billAssignedToId = :vendorId
               and (vp.paymentStatus = :pendingPayment
                    or (vp.commissionPercent is not null and vp.commissionStatus = :pendingCommission))
            """)
    long countActionableForVendor(
            @Param("vendorType") BillPayment.AssignedTo vendorType,
            @Param("vendorId") String vendorId,
            @Param("pendingPayment") VendorPayment.PaymentStatus pendingPayment,
            @Param("pendingCommission") VendorPayment.CommissionStatus pendingCommission);

    default long countActionableForVendor(String vendorId) {
        return countActionableForVendor(
                BillPayment.AssignedTo.VENDOR,
                vendorId,
                VendorPayment.PaymentStatus.PENDING,
                VendorPayment.CommissionStatus.PENDING);
    }

    @Modifying(flushAutomatically = true)
    @Query("""
            update VendorPayment vp
               set vp.paymentStatus = :paidStatus,
                   vp.paymentMode = :mode,
                   vp.paymentMadeOn = :madeOn,
                   vp.paymentMadeBy = :madeBy,
                   vp.paymentMadeById = :madeById,
                   vp.paymentReferenceId = :ref
             where vp.id in :ids
               and vp.paymentStatus = :pendingStatus
            """)
    int markReimbursedByIds(
            @Param("ids") Collection<UUID> ids,
            @Param("mode") String mode,
            @Param("madeOn") Instant madeOn,
            @Param("madeBy") VendorPayment.PaymentMadeBy madeBy,
            @Param("madeById") String madeById,
            @Param("ref") String ref,
            @Param("pendingStatus") VendorPayment.PaymentStatus pendingStatus,
            @Param("paidStatus") VendorPayment.PaymentStatus paidStatus);

    default int markReimbursedByIds(
            Collection<UUID> ids,
            String mode,
            Instant madeOn,
            VendorPayment.PaymentMadeBy madeBy,
            String madeById,
            String ref) {
        return markReimbursedByIds(
                ids, mode, madeOn, madeBy, madeById, ref,
                VendorPayment.PaymentStatus.PENDING, VendorPayment.PaymentStatus.PAID);
    }

    @Modifying(flushAutomatically = true)
    @Query("""
            update VendorPayment vp
               set vp.commissionReceived = true,
                   vp.commissionStatus = :receivedStatus,
                   vp.commissionReferenceId = :ref,
                   vp.commissionMode = :mode
             where vp.id in :ids
               and vp.paymentStatus = :paidStatus
               and vp.commissionReceived = false
            """)
    int markCommissionReceivedByIds(
            @Param("ids") Collection<UUID> ids,
            @Param("ref") String ref,
            @Param("mode") String mode,
            @Param("paidStatus") VendorPayment.PaymentStatus paidStatus,
            @Param("receivedStatus") VendorPayment.CommissionStatus receivedStatus);

    default int markCommissionReceivedByIds(Collection<UUID> ids, String ref, String mode) {
        return markCommissionReceivedByIds(
                ids, ref, mode,
                VendorPayment.PaymentStatus.PAID, VendorPayment.CommissionStatus.RECEIVED);
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from VendorPayment vp where vp.billPaymentId in :paymentIds")
    int deleteByBillPaymentIdIn(@Param("paymentIds") Collection<UUID> paymentIds);
}
