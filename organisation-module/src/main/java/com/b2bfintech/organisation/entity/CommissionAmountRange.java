package com.b2bfintech.organisation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/** An inclusive amount band owned by one category and operator. Several vendors can share it. */
@Entity
@Table(name = "range")
@Getter
@Setter
@NoArgsConstructor
public class CommissionAmountRange {

    @Id
    @GeneratedValue
    @Column(name = "range_id")
    private UUID id;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(name = "operator_id", nullable = false, length = 80)
    private String operatorId;

    @Column(name = "operator_name", nullable = false, length = 300)
    private String operatorName;

    @Column(name = "min", nullable = false, precision = 14, scale = 2)
    private BigDecimal minAmount;

    @Column(name = "max", precision = 14, scale = 2)
    private BigDecimal maxAmount;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    public boolean contains(BigDecimal amount) {
        if (amount == null || amount.compareTo(minAmount) < 0) {
            return false;
        }
        return maxAmount == null || amount.compareTo(maxAmount) <= 0;
    }
}
