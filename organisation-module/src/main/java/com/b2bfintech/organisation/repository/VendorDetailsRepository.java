package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.entity.CorpDetails;
import com.b2bfintech.organisation.entity.VendorDetails;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface VendorDetailsRepository extends JpaRepository<VendorDetails, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from VendorDetails v where v.vendorId = :id")
    Optional<VendorDetails> lockById(@Param("id") String id);

    List<VendorDetails> findAllByOrderByNameAsc();

    interface VendorDailyLimitRow {
        String getVendorId();
        BigDecimal getDailyAssignmentLimit();
    }

    @Query("select v.vendorId as vendorId, v.dailyAssignmentLimit as dailyAssignmentLimit from VendorDetails v")
    List<VendorDailyLimitRow> findAllDailyLimits();

    @Query("select v.accountStatus from VendorDetails v where v.vendorId = :vendorId")
    Optional<Client.ClientStatus> findAccountStatusById(@Param("vendorId") String vendorId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update VendorDetails v set v.accountStatus = :status, v.active = :active where v.vendorId = :vendorId")
    int updateAccountStatus(
            @Param("vendorId") String vendorId,
            @Param("status") Client.ClientStatus status,
            @Param("active") boolean active);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update VendorDetails v set v.dailyAssignmentLimit = :limit where v.vendorId = :vendorId")
    int updateDailyAssignmentLimit(@Param("vendorId") String vendorId, @Param("limit") BigDecimal limit);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update VendorDetails v
               set v.onboardingStatus = :completeStatus,
                   v.agreementStatus = case when v.agreementStatus = :notStartedAgreement then :pendingAgreement else v.agreementStatus end
             where v.vendorId = :vendorId
            """)
    int markKycComplete(
            @Param("vendorId") String vendorId,
            @Param("completeStatus") CorpDetails.OnboardingStatus completeStatus,
            @Param("notStartedAgreement") CorpDetails.AgreementStatus notStartedAgreement,
            @Param("pendingAgreement") CorpDetails.AgreementStatus pendingAgreement);

    default int markKycComplete(String vendorId) {
        return markKycComplete(
                vendorId,
                CorpDetails.OnboardingStatus.COMPLETE,
                CorpDetails.AgreementStatus.NOT_STARTED,
                CorpDetails.AgreementStatus.PENDING);
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update VendorDetails v
               set v.agreementStatus = :signedStatus,
                   v.agreementSigned = true
             where v.vendorId = :vendorId
            """)
    int markContractSigned(
            @Param("vendorId") String vendorId,
            @Param("signedStatus") CorpDetails.AgreementStatus signedStatus);

    default int markContractSigned(String vendorId) {
        return markContractSigned(vendorId, CorpDetails.AgreementStatus.SIGNED);
    }
}
