package com.b2bfintech.organisation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One bill amount counted against a vendor's daily assignment limit. Sending the bill back does not remove it. */
@Entity
@Table(name = "vendor_assignment_usage")
@Getter
@Setter
@NoArgsConstructor
public class VendorAssignmentUsage {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "vendor_id", nullable = false, length = 8)
    private String vendorId;

    @Column(name = "bill_payment_id", nullable = false)
    private UUID billPaymentId;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(name = "assigned_at", nullable = false, updatable = false)
    private Instant assignedAt;

    @PrePersist
    void onCreate() {
        if (assignedAt == null) {
            assignedAt = Instant.now();
        }
    }
}
