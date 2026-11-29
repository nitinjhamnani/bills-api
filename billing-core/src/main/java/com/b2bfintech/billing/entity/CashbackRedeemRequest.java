package com.b2bfintech.billing.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A request to take cashback out of a corporate or salesperson wallet. */
@Entity
@Table(name = "cashback_redeem_requests")
@Getter
@Setter
@NoArgsConstructor
public class CashbackRedeemRequest {

    @Id
    @GeneratedValue
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "owner_type", nullable = false, length = 16)
    private OwnerType ownerType;

    @Column(name = "corporate_id", length = 8)
    private String corporateId;

    @Column(name = "agent_user_id", length = 6)
    private String agentUserId;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 24)
    private RequestType requestType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status = Status.PENDING;

    @Column(name = "requested_by_id", length = 6)
    private String requestedById;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "decided_by_id", length = 6)
    private String decidedById;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "payment_mode", length = 40)
    private String paymentMode;

    @Column(name = "payment_reference_id", length = 120)
    private String paymentReferenceId;

    @Column(name = "payment_made_on")
    private Instant paymentMadeOn;

    public enum OwnerType {
        CORPORATE, AGENT
    }

    public enum RequestType {
        ADD_TO_WALLET, BANK_SETTLEMENT
    }

    public enum Status {
        PENDING, APPROVED, REJECTED
    }
}
