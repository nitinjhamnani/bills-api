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

/** Cashback Paytrix owes after a corporate pays a bill. An agent split adds a second row for the same bill. */
@Entity
@Table(name = "cashback_payments")
@Getter
@Setter
@NoArgsConstructor
public class CashbackPayment {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "bill_payment_id", nullable = false)
    private UUID billPaymentId;

    @Column(name = "bill_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal billAmount;

    @Column(name = "bill_paid_on", nullable = false)
    private Instant billPaidOn;

    @Column(name = "corporate_id", nullable = false, length = 8)
    private String corporateId;

    @Enumerated(EnumType.STRING)
    @Column(name = "payee_type", nullable = false, length = 16)
    private PayeeType payeeType;

    @Column(name = "payee_name", nullable = false, length = 200)
    private String payeeName;

    /** The salesperson who earned an agent row. Empty for the corporate's own row. */
    @Column(name = "agent_user_id", length = 6)
    private String agentUserId;

    @Column(name = "cashback_percent", nullable = false, precision = 6, scale = 3)
    private BigDecimal cashbackPercent;

    @Column(name = "cashback_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal cashbackAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 16)
    private PaymentStatus paymentStatus = PaymentStatus.PENDING;

    @Column(name = "payment_mode", length = 40)
    private String paymentMode;

    @Column(name = "payment_made_on")
    private Instant paymentMadeOn;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_made_by", length = 16)
    private PaymentMadeBy paymentMadeBy;

    @Column(name = "payment_made_by_id", length = 6)
    private String paymentMadeById;

    @Column(name = "payment_reference_id", length = 120)
    private String paymentReferenceId;

    public enum PayeeType {
        CORPORATE, AGENT
    }

    public enum PaymentStatus {
        PENDING, PAID
    }

    public enum PaymentMadeBy {
        ADMIN, CHECKER, MAKER
    }
}
