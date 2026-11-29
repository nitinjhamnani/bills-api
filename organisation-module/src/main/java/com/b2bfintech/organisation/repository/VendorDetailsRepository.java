package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.VendorDetails;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface VendorDetailsRepository extends JpaRepository<VendorDetails, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from VendorDetails v where v.vendorId = :id")
    Optional<VendorDetails> lockById(@Param("id") String id);
}
