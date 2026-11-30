package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.entity.CorpDetails;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CorpDetailsRepository extends JpaRepository<CorpDetails, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CorpDetails c WHERE c.corpId = :id")
    Optional<CorpDetails> lockById(@Param("id") String id);

    boolean existsByOnboardedByAndOnboardedById(CorpDetails.OnboardedBy onboardedBy, String onboardedById);

    List<CorpDetails> findByOnboardedByAndOnboardedByIdOrderByNameAsc(
            CorpDetails.OnboardedBy onboardedBy, String onboardedById);

    List<CorpDetails> findAllByOrderByNameAsc();

    List<CorpDetails> findByOnboardedByOrderByNameAsc(CorpDetails.OnboardedBy onboardedBy);

    default List<CorpDetails> findAssignedToSales() {
        return findByOnboardedByOrderByNameAsc(CorpDetails.OnboardedBy.ORG_SALES);
    }

    @Query("select c.accountStatus from CorpDetails c where c.corpId = :corpId")
    Optional<Client.ClientStatus> findAccountStatusById(@Param("corpId") String corpId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update CorpDetails c set c.accountStatus = :status, c.active = :active where c.corpId = :corpId")
    int updateAccountStatus(
            @Param("corpId") String corpId,
            @Param("status") Client.ClientStatus status,
            @Param("active") boolean active);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update CorpDetails c set c.onboardedBy = :onboardedBy, c.onboardedById = :onboardedById where c.corpId = :corpId")
    int updateSalesAssignment(
            @Param("corpId") String corpId,
            @Param("onboardedBy") CorpDetails.OnboardedBy onboardedBy,
            @Param("onboardedById") String onboardedById);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update CorpDetails c
               set c.onboardedBy = null,
                   c.onboardedById = null
             where c.onboardedBy = :salesType
               and c.onboardedById = :salesUserId
               and c.corpId not in :keepIds
            """)
    int clearSalesPersonNotIn(
            @Param("salesType") CorpDetails.OnboardedBy salesType,
            @Param("salesUserId") String salesUserId,
            @Param("keepIds") Collection<String> keepIds);

    default int clearSalesPersonNotIn(String salesUserId, Collection<String> keepIds) {
        return clearSalesPersonNotIn(CorpDetails.OnboardedBy.ORG_SALES, salesUserId, keepIds);
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update CorpDetails c
               set c.onboardedBy = null,
                   c.onboardedById = null
             where c.onboardedBy = :salesType
               and c.onboardedById = :salesUserId
            """)
    int clearAllForSalesPerson(
            @Param("salesType") CorpDetails.OnboardedBy salesType,
            @Param("salesUserId") String salesUserId);

    default int clearAllForSalesPerson(String salesUserId) {
        return clearAllForSalesPerson(CorpDetails.OnboardedBy.ORG_SALES, salesUserId);
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update CorpDetails c
               set c.onboardedBy = :salesType,
                   c.onboardedById = :salesUserId
             where c.corpId in :corpIds
            """)
    int assignSalesPersonIn(
            @Param("corpIds") Collection<String> corpIds,
            @Param("salesType") CorpDetails.OnboardedBy salesType,
            @Param("salesUserId") String salesUserId);

    default int assignSalesPersonIn(Collection<String> corpIds, String salesUserId) {
        return assignSalesPersonIn(corpIds, CorpDetails.OnboardedBy.ORG_SALES, salesUserId);
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update CorpDetails c
               set c.onboardingStatus = :completeStatus,
                   c.agreementStatus = case when c.agreementStatus = :notStartedAgreement then :pendingAgreement else c.agreementStatus end
             where c.corpId = :corpId
            """)
    int markKycComplete(
            @Param("corpId") String corpId,
            @Param("completeStatus") CorpDetails.OnboardingStatus completeStatus,
            @Param("notStartedAgreement") CorpDetails.AgreementStatus notStartedAgreement,
            @Param("pendingAgreement") CorpDetails.AgreementStatus pendingAgreement);

    default int markKycComplete(String corpId) {
        return markKycComplete(
                corpId,
                CorpDetails.OnboardingStatus.COMPLETE,
                CorpDetails.AgreementStatus.NOT_STARTED,
                CorpDetails.AgreementStatus.PENDING);
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update CorpDetails c
               set c.agreementStatus = :signedStatus,
                   c.agreementSigned = true
             where c.corpId = :corpId
            """)
    int markContractSigned(
            @Param("corpId") String corpId,
            @Param("signedStatus") CorpDetails.AgreementStatus signedStatus);

    default int markContractSigned(String corpId) {
        return markContractSigned(corpId, CorpDetails.AgreementStatus.SIGNED);
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CorpDetails c where c.corpId = :corpId")
    int deleteByCorpId(@Param("corpId") String corpId);
}
