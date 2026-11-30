package com.b2bfintech.billing.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** One observed bill-generation day for a category and operator. The calendar date itself is not stored. */
@Entity
@Table(
        name = "bill_generation_day",
        uniqueConstraints = @UniqueConstraint(
                name = "bill_generation_day_unique",
                columnNames = {"category_id", "operator_id", "day_number", "day_name"}))
@Getter
@Setter
@NoArgsConstructor
public class BillGenerationDay {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(name = "category_name", nullable = false, length = 200)
    private String categoryName;

    @Column(name = "operator_id", nullable = false, length = 80)
    private String operatorId;

    @Column(name = "operator_name", nullable = false, length = 300)
    private String operatorName;

    /** Day of the month, from 1 to 31. */
    @Column(name = "day_number", nullable = false)
    private int dayNumber;

    /** Monday through Sunday. */
    @Column(name = "day_name", nullable = false, length = 9)
    private String dayName;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}
