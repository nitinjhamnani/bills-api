package com.b2bfintech.organisation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A corporate's cashback for one operator. Only an approved, active row is used when the corporate pays. */
@Entity
@Table(name = "cashbacks")
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor
public class Cashback {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(name = "operator_id", nullable = false, length = 80)
    private String operatorId;

    @Column(name = "operator_name", nullable = false, length = 300)
    private String operatorName;

    @Column(name = "corporate_id", nullable = false, length = 8)
    private String corporateId;

    @Column(name = "corporate_name", nullable = false, length = 200)
    private String corporateName;

    @Column(name = "agent_split", nullable = false)
    private boolean agentSplit;

    @Column(name = "agent_name", length = 200)
    private String agentName;

    @Column(name = "agent_nickname", length = 80)
    private String agentNickname;

    @Column(name = "corporate_cashback", nullable = false, precision = 6, scale = 3)
    private BigDecimal corporateCashback;

    @Column(name = "agent_cashback", precision = 6, scale = 3)
    private BigDecimal agentCashback;

    /** Corporate percentage plus the agent percentage. */
    @Column(name = "cashback", nullable = false, precision = 6, scale = 3)
    private BigDecimal totalCashback;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private Status status = Status.APPROVED;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "created_by_id", length = 6, updatable = false)
    private String createdById;

    @Column(name = "updated_by_id", length = 6)
    private String updatedById;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public boolean isLive() {
        return active && status == Status.APPROVED;
    }

    public enum Status {
        APPROVED, DRAFT
    }
}
