package com.b2bfintech.organisation.service;

import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.organisation.entity.CommissionAmountRange;
import com.b2bfintech.organisation.repository.CommissionAmountRangeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class CommissionRangeService {

    private final CommissionAmountRangeRepository rangeRepository;

    public CommissionRangeService(CommissionAmountRangeRepository rangeRepository) {
        this.rangeRepository = rangeRepository;
    }

    @Transactional(readOnly = true)
    public List<CommissionAmountRange> list(UUID categoryId, String operatorId) {
        if (categoryId == null) {
            return rangeRepository.findAllByOrderByOperatorNameAscMinAmountAsc();
        }
        if (operatorId == null || operatorId.isBlank()) {
            return rangeRepository.findByCategoryIdOrderByOperatorNameAscMinAmountAsc(categoryId);
        }
        return rangeRepository.findByCategoryIdAndOperatorIdOrderByMinAmountAsc(categoryId, operatorId.trim());
    }

    @Transactional(readOnly = true)
    public CommissionAmountRange get(UUID id) {
        return rangeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Amount range not found"));
    }

    /** Active ranges on one operator that share a rupee with another active range there. */
    public Set<UUID> overlappingActiveIds(List<CommissionAmountRange> ranges) {
        Set<UUID> overlapping = new HashSet<>();
        for (int i = 0; i < ranges.size(); i++) {
            CommissionAmountRange left = ranges.get(i);
            if (!left.isActive()) {
                continue;
            }
            for (int j = i + 1; j < ranges.size(); j++) {
                CommissionAmountRange right = ranges.get(j);
                if (!right.isActive() || !sameOperator(left, right)) {
                    continue;
                }
                if (overlaps(left.getMinAmount(), left.getMaxAmount(), right.getMinAmount(), right.getMaxAmount())) {
                    overlapping.add(left.getId());
                    overlapping.add(right.getId());
                }
            }
        }
        return overlapping;
    }

    @Transactional
    public CommissionAmountRange add(
            UUID categoryId, String operatorId, String operatorName, BigDecimal minAmount, BigDecimal maxAmount) {
        BigDecimal min = money(minAmount, "Enter a minimum amount");
        BigDecimal max = maxAmount == null ? null : money(maxAmount, "Enter a maximum amount");
        assertBounds(min, max);
        String operator = operatorId.trim();
        if (hasActiveOverlap(categoryId, operator)) {
            throw new BadRequestException(
                    "This operator has amount ranges that share a rupee. Edit or deactivate one of them before adding another.");
        }
        assertNoOverlap(min, max, categoryId, operator, null);
        CommissionAmountRange range = new CommissionAmountRange();
        range.setCategoryId(categoryId);
        range.setOperatorId(operator);
        range.setOperatorName(operatorName.trim());
        range.setMinAmount(min);
        range.setMaxAmount(max);
        range.setActive(true);
        return rangeRepository.save(range);
    }

    /** Moves the band. Every vendor linked to this range follows it. */
    @Transactional
    public CommissionAmountRange updateBounds(UUID id, BigDecimal minAmount, BigDecimal maxAmount) {
        CommissionAmountRange range = get(id);
        BigDecimal min = money(minAmount, "Enter a minimum amount");
        BigDecimal max = maxAmount == null ? null : money(maxAmount, "Enter a maximum amount");
        assertBounds(min, max);
        if (range.isActive()) {
            assertNoOverlap(min, max, range.getCategoryId(), range.getOperatorId(), range.getId());
        }
        range.setMinAmount(min);
        range.setMaxAmount(max);
        return rangeRepository.save(range);
    }

    /** An inactive range is hidden from the commission form. Reactivating it must not overlap an active range. */
    @Transactional
    public CommissionAmountRange setActive(UUID id, boolean active) {
        CommissionAmountRange range = get(id);
        if (range.isActive() == active) {
            return range;
        }
        if (active) {
            assertNoOverlap(range.getMinAmount(), range.getMaxAmount(), range.getCategoryId(), range.getOperatorId(), range.getId());
        }
        rangeRepository.updateActiveStatus(id, active);
        range.setActive(active);
        return range;
    }

    private boolean hasActiveOverlap(UUID categoryId, String operatorId) {
        List<CommissionAmountRange> active = rangeRepository.findByCategoryIdAndOperatorIdAndActiveTrue(categoryId, operatorId);
        return !overlappingActiveIds(active).isEmpty();
    }

    private void assertNoOverlap(BigDecimal min, BigDecimal max, UUID categoryId, String operatorId, UUID ignoreId) {
        for (CommissionAmountRange existing : rangeRepository.findByCategoryIdAndOperatorIdOrderByMinAmountAsc(categoryId, operatorId)) {
            if (existing.getId().equals(ignoreId)) {
                continue;
            }
            if (sameMoney(min, existing.getMinAmount()) && sameMoney(max, existing.getMaxAmount())) {
                throw new BadRequestException("This operator already has this amount range");
            }
            if (existing.isActive() && overlaps(min, max, existing.getMinAmount(), existing.getMaxAmount())) {
                throw new BadRequestException(
                        "This range overlaps " + describe(existing)
                                + ". Minimum and maximum are inclusive, so two active ranges cannot share an amount.");
            }
        }
    }

    private static boolean sameMoney(BigDecimal left, BigDecimal right) {
        if (left == null || right == null) {
            return left == null && right == null;
        }
        return left.compareTo(right) == 0;
    }

    private static void assertBounds(BigDecimal min, BigDecimal max) {
        if (min.signum() < 0) {
            throw new BadRequestException("Minimum amount cannot be negative");
        }
        if (max != null && max.compareTo(min) < 0) {
            throw new BadRequestException("Maximum amount must be at least the minimum");
        }
    }

    private static boolean sameOperator(CommissionAmountRange left, CommissionAmountRange right) {
        return left.getCategoryId().equals(right.getCategoryId()) && left.getOperatorId().equals(right.getOperatorId());
    }

    public static boolean overlaps(BigDecimal aMin, BigDecimal aMax, BigDecimal bMin, BigDecimal bMax) {
        boolean aEndsBeforeB = aMax != null && aMax.compareTo(bMin) < 0;
        boolean bEndsBeforeA = bMax != null && bMax.compareTo(aMin) < 0;
        return !aEndsBeforeB && !bEndsBeforeA;
    }

    public static String describe(CommissionAmountRange range) {
        if (range.getMaxAmount() == null) {
            return range.getMinAmount().toPlainString() + " and above";
        }
        return range.getMinAmount().toPlainString() + "–" + range.getMaxAmount().toPlainString();
    }

    private static BigDecimal money(BigDecimal value, String missing) {
        if (value == null) {
            throw new BadRequestException(missing);
        }
        if (value.stripTrailingZeros().scale() > 2) {
            throw new BadRequestException("Amounts can have at most 2 decimal places");
        }
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }
}
