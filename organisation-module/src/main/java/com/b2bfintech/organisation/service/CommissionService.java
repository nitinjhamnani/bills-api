package com.b2bfintech.organisation.service;

import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.entity.Commission;
import com.b2bfintech.organisation.entity.CommissionAmountRange;
import com.b2bfintech.organisation.entity.CommissionLog;
import com.b2bfintech.organisation.repository.CommissionAmountRangeRepository;
import com.b2bfintech.organisation.repository.CommissionLogRepository;
import com.b2bfintech.organisation.repository.CommissionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * A new commission is approved immediately. A vendor can hold one active commission on a range.
 * Several vendors can share that range at different percents. Every change is written to
 * {@code commission_log}.
 */
@Service
public class CommissionService {

    private final CommissionRepository repository;
    private final CommissionAmountRangeRepository rangeRepository;
    private final CommissionLogRepository logRepository;
    private final ClientService clientService;

    public CommissionService(CommissionRepository repository, CommissionAmountRangeRepository rangeRepository,
                             CommissionLogRepository logRepository, ClientService clientService) {
        this.repository = repository;
        this.rangeRepository = rangeRepository;
        this.logRepository = logRepository;
        this.clientService = clientService;
    }

    @Transactional(readOnly = true)
    public List<Commission> list(String vendorId) {
        List<Commission> rows = vendorId == null
                ? repository.findAllWithRange()
                : repository.findByVendorWithRange(vendorId);
        return rows.stream()
                .sorted(Comparator.comparing(Commission::isActive).reversed()
                        .thenComparing(row -> row.getAmountRange().getOperatorName(), String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(row -> row.getAmountRange().getMinAmount())
                        .thenComparing(Commission::getVendorName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Transactional(readOnly = true)
    public Commission get(UUID id) {
        return repository.findOneWithRange(id).orElseThrow(() -> new ResourceNotFoundException("Commission not found"));
    }

    @Transactional(readOnly = true)
    public List<CommissionLog> history(UUID id) {
        get(id);
        return logRepository.findByCommissionIdOrderByCreatedAtDesc(id);
    }

    @Transactional
    public Commission create(UUID categoryId, String operatorId, UUID rangeId, String vendorId, BigDecimal percent, Actor actor) {
        Client vendor = requireSelectableVendor(vendorId);
        CommissionAmountRange range = requireRange(categoryId, operatorId, rangeId);
        if (!range.isActive()) {
            throw new BadRequestException("This amount range is inactive");
        }
        assertVendorFree(range, vendor.getId(), null, vendor.getClientName());
        Commission commission = new Commission();
        commission.setAmountRange(range);
        commission.setVendorId(vendor.getId());
        commission.setVendorName(vendor.getClientName());
        commission.setCommission(percent(percent));
        commission.setStatus(Commission.Status.APPROVED);
        commission.setActive(true);
        commission.setCreatedById(actor.userId());
        commission.setUpdatedById(actor.userId());
        Commission saved = repository.save(commission);
        record(saved.getId(), CommissionLog.Action.CREATED,
                "Created as approved. Amount " + describe(range) + ". Commission " + saved.getCommission().toPlainString() + "%.",
                actor);
        return saved;
    }

    /** The vendor can move to another range of the same operator. The percent can change. */
    @Transactional
    public Commission update(UUID id, UUID rangeId, BigDecimal percent, Actor actor) {
        Commission commission = get(id);
        CommissionAmountRange current = commission.getAmountRange();
        CommissionAmountRange next = requireRange(current.getCategoryId(), current.getOperatorId(), rangeId);
        if (!next.getId().equals(current.getId()) && !next.isActive()) {
            throw new BadRequestException("This amount range is inactive");
        }
        BigDecimal nextPercent = percent(percent);
        String changes = describeChanges(current, next, commission.getCommission(), nextPercent);
        if (changes.isEmpty()) {
            return commission;
        }
        if (!next.getId().equals(current.getId())) {
            assertVendorFree(next, commission.getVendorId(), commission.getId(), commission.getVendorName());
        }
        commission.setAmountRange(next);
        commission.setCommission(nextPercent);
        commission.setUpdatedById(actor.userId());
        Commission saved = repository.save(commission);
        record(saved.getId(), CommissionLog.Action.UPDATED, changes, actor);
        return saved;
    }

    @Transactional
    public Commission approve(UUID id, Actor actor) {
        Commission commission = get(id);
        if (commission.getStatus() == Commission.Status.APPROVED) {
            throw new BadRequestException("This commission is already approved");
        }
        java.time.Instant now = java.time.Instant.now();
        if (repository.markApproved(id, actor.userId(), now) == 0) {
            throw new BadRequestException("This commission is already approved");
        }
        commission.setStatus(Commission.Status.APPROVED);
        commission.setUpdatedById(actor.userId());
        commission.setUpdatedAt(now);
        record(commission.getId(), CommissionLog.Action.APPROVED, "Approved.", actor);
        return commission;
    }

    @Transactional
    public Commission setActive(UUID id, boolean active, Actor actor) {
        Commission commission = get(id);
        if (commission.isActive() == active) {
            return commission;
        }
        if (active) {
            if (!commission.getAmountRange().isActive()) {
                throw new BadRequestException("Activate the amount range before turning this commission on");
            }
            assertVendorFree(commission.getAmountRange(), commission.getVendorId(), commission.getId(), commission.getVendorName());
        }
        commission.setActive(active);
        commission.setUpdatedById(actor.userId());
        java.time.Instant now = java.time.Instant.now();
        repository.updateActiveStatus(id, active, actor.userId(), now);
        commission.setUpdatedAt(now);
        record(commission.getId(), active ? CommissionLog.Action.ACTIVATED : CommissionLog.Action.DEACTIVATED,
                active ? "Activated." : "Deactivated.", actor);
        return commission;
    }

    @Transactional
    public void delete(UUID id, Actor actor) {
        Commission commission = get(id);
        CommissionAmountRange range = commission.getAmountRange();
        record(commission.getId(), CommissionLog.Action.DELETED,
                "Deleted. " + commission.getVendorName() + ", " + range.getOperatorName()
                        + ", " + describe(range) + ", " + commission.getCommission().toPlainString() + "%.",
                actor);
        repository.delete(commission);
    }

    /** Approved, active commissions on an active range for this operator, for assigning a paid bill. */
    @Transactional(readOnly = true)
    public List<Commission> liveRates(UUID categoryId, String operatorId) {
        if (categoryId == null || operatorId == null) {
            return List.of();
        }
        return repository.findByOperator(categoryId, operatorId).stream()
                .filter(Commission::isLive)
                .filter(row -> row.getAmountRange().isActive())
                .toList();
    }

    private Client requireSelectableVendor(String vendorId) {
        Client vendor = clientService.getById(vendorId);
        if (vendor.getClientType() != Client.ClientType.VENDOR) {
            throw new BadRequestException("A commission can only be for a vendor");
        }
        if (vendor.getStatus() != Client.ClientStatus.ACTIVE && vendor.getStatus() != Client.ClientStatus.PENDING) {
            throw new BadRequestException(vendor.getClientName() + " is not available for a commission");
        }
        return vendor;
    }

    private CommissionAmountRange requireRange(UUID categoryId, String operatorId, UUID rangeId) {
        CommissionAmountRange range = rangeRepository.findById(rangeId)
                .orElseThrow(() -> new BadRequestException("Amount range not found"));
        if (!range.getCategoryId().equals(categoryId) || !range.getOperatorId().equals(operatorId)) {
            throw new BadRequestException("This range is not for the selected operator");
        }
        return range;
    }

    private void assertVendorFree(CommissionAmountRange range, String vendorId, UUID exceptId, String vendorName) {
        boolean taken = repository.findByVendorIdAndAmountRange_IdAndActiveTrue(vendorId, range.getId()).stream()
                .anyMatch(other -> exceptId == null || !exceptId.equals(other.getId()));
        if (taken) {
            throw new BadRequestException(vendorName + " already has a commission for "
                    + describe(range) + " on " + range.getOperatorName() + ".");
        }
    }

    private void record(UUID commissionId, CommissionLog.Action action, String summary, Actor actor) {
        CommissionLog entry = new CommissionLog();
        entry.setCommissionId(commissionId);
        entry.setAction(action);
        entry.setSummary(summary.length() > 500 ? summary.substring(0, 497) + "..." : summary);
        entry.setActorUserId(actor.userId());
        entry.setActorName(actor.name());
        logRepository.save(entry);
    }

    private static String describeChanges(
            CommissionAmountRange current, CommissionAmountRange next, BigDecimal currentPercent, BigDecimal percent) {
        StringBuilder changes = new StringBuilder();
        if (!current.getId().equals(next.getId())) {
            appendChange(changes, "Amount range", describe(current), describe(next));
        }
        if (currentPercent.compareTo(percent) != 0) {
            appendChange(changes, "Commission", currentPercent.toPlainString() + "%", percent.toPlainString() + "%");
        }
        return changes.toString();
    }

    private static void appendChange(StringBuilder changes, String label, String from, String to) {
        if (!changes.isEmpty()) {
            changes.append(' ');
        }
        changes.append(label).append(' ').append(from).append(" → ").append(to).append('.');
    }

    private static String describe(CommissionAmountRange range) {
        return "₹" + CommissionRangeService.describe(range).replace("–", "–₹");
    }

    public static BigDecimal percent(BigDecimal value) {
        if (value == null) {
            throw new BadRequestException("Enter a commission percent");
        }
        if (value.stripTrailingZeros().scale() > 3) {
            throw new BadRequestException("Commission percent can have at most 3 decimal places");
        }
        if (value.compareTo(BigDecimal.ZERO) <= 0 || value.compareTo(new BigDecimal("100")) > 0) {
            throw new BadRequestException("Commission percent must be greater than 0 and at most 100");
        }
        return value.setScale(3, RoundingMode.HALF_UP);
    }

    public record Actor(String userId, String name) {
    }
}
