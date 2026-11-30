package com.b2bfintech.organisation.service;

import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.organisation.entity.Cashback;
import com.b2bfintech.organisation.entity.CashbackLog;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.repository.CashbackLogRepository;
import com.b2bfintech.organisation.repository.CashbackRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A new cashback rule is approved immediately. A corporate has one active rule per operator.
 * Every change is written to {@code cashback_log}.
 */
@Service
public class CashbackService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final CashbackRepository repository;
    private final CashbackLogRepository logRepository;
    private final ClientService clientService;

    public CashbackService(CashbackRepository repository, CashbackLogRepository logRepository,
                           ClientService clientService) {
        this.repository = repository;
        this.logRepository = logRepository;
        this.clientService = clientService;
    }

    @Transactional(readOnly = true)
    public List<Cashback> list(String corporateId) {
        return repository.findByCorporateIdOrderByCreatedAtDesc(corporateId).stream()
                .sorted(Comparator.comparing(Cashback::isActive).reversed()
                        .thenComparing(Cashback::getOperatorName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Transactional(readOnly = true)
    public Cashback get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Reward rule not found"));
    }

    @Transactional(readOnly = true)
    public Optional<Cashback> liveFor(String corporateId, String operatorId) {
        if (corporateId == null || corporateId.isBlank() || operatorId == null || operatorId.isBlank()) {
            return Optional.empty();
        }
        return repository.findByCorporateIdAndOperatorIdAndActiveTrue(corporateId, operatorId.trim())
                .filter(Cashback::isLive);
    }

    @Transactional
    public Cashback create(NewCashback request, Actor actor) {
        Client corporate = requireCorporate(request.corporateId());
        Cashback cashback = new Cashback();
        cashback.setCategoryId(request.categoryId());
        cashback.setOperatorId(request.operatorId().trim());
        cashback.setOperatorName(request.operatorName().trim());
        cashback.setCorporateId(corporate.getId());
        cashback.setCorporateName(corporate.getClientName());
        cashback.setStatus(Cashback.Status.APPROVED);
        cashback.setActive(true);
        cashback.setCreatedById(actor.userId());
        cashback.setUpdatedById(actor.userId());
        requireSalesperson(corporate, request.agentSplit());
        applyRates(cashback, request.corporateCashback(), request.agentSplit(), request.agentCashback());
        assertOneActive(cashback);
        Cashback saved = repository.save(cashback);
        record(saved.getId(), CashbackLog.Action.CREATED, "Created as approved. " + describe(saved), actor);
        return saved;
    }

    /** Percentages and the agent split can change. An approved rule stays approved. */
    @Transactional
    public Cashback update(UUID id, BigDecimal corporateCashback, boolean agentSplit,
                           BigDecimal agentCashback, Actor actor) {
        Cashback cashback = get(id);
        requireSalesperson(requireCorporate(cashback.getCorporateId()), agentSplit);
        String before = describe(cashback);
        applyRates(cashback, corporateCashback, agentSplit, agentCashback);
        cashback.setUpdatedById(actor.userId());
        if (cashback.isActive()) {
            assertOneActive(cashback);
        }
        String after = describe(cashback);
        if (before.equals(after)) {
            return cashback;
        }
        Cashback saved = repository.save(cashback);
        record(saved.getId(), CashbackLog.Action.UPDATED, before + " → " + after, actor);
        return saved;
    }

    @Transactional
    public Cashback setActive(UUID id, boolean active, Actor actor) {
        Cashback cashback = get(id);
        if (cashback.isActive() == active) {
            return cashback;
        }
        cashback.setActive(active);
        cashback.setUpdatedById(actor.userId());
        if (active) {
            assertOneActive(cashback);
        }
        java.time.Instant now = java.time.Instant.now();
        repository.updateActiveStatus(id, active, actor.userId(), now);
        cashback.setUpdatedAt(now);
        record(cashback.getId(), active ? CashbackLog.Action.ACTIVATED : CashbackLog.Action.DEACTIVATED,
                active ? "Activated." : "Deactivated.", actor);
        return cashback;
    }

    @Transactional
    public void delete(UUID id, Actor actor) {
        Cashback cashback = get(id);
        record(cashback.getId(), CashbackLog.Action.DELETED,
                "Deleted. " + cashback.getCorporateName() + ", " + cashback.getOperatorName() + ". " + describe(cashback),
                actor);
        repository.delete(cashback);
    }

    private void requireSalesperson(Client corporate, boolean agentSplit) {
        if (!agentSplit) {
            return;
        }
        if (corporate.getSalesUserId() == null || corporate.getSalesUserId().isBlank()) {
            throw new BadRequestException("Assign a salesperson to " + corporate.getClientName()
                    + " before splitting rewards");
        }
    }

    private void applyRates(Cashback cashback, BigDecimal corporateCashback, boolean agentSplit, BigDecimal agentCashback) {
        BigDecimal corporate = percent(corporateCashback, "Corporate reward");
        cashback.setAgentName(null);
        cashback.setAgentNickname(null);
        if (!agentSplit) {
            cashback.setAgentSplit(false);
            cashback.setAgentCashback(null);
            cashback.setCorporateCashback(corporate);
            cashback.setTotalCashback(corporate);
            return;
        }
        BigDecimal agent = percent(agentCashback, "Agent reward");
        BigDecimal total = corporate.add(agent);
        if (total.compareTo(HUNDRED) > 0) {
            throw new BadRequestException("Corporate and agent reward together must be at most 100");
        }
        cashback.setAgentSplit(true);
        cashback.setAgentCashback(agent);
        cashback.setCorporateCashback(corporate);
        cashback.setTotalCashback(total.setScale(3, RoundingMode.HALF_UP));
    }

    private void assertOneActive(Cashback cashback) {
        if (!cashback.isActive()) {
            return;
        }
        repository.findByCorporateIdAndOperatorIdAndActiveTrue(cashback.getCorporateId(), cashback.getOperatorId())
                .filter(other -> cashback.getId() == null || !other.getId().equals(cashback.getId()))
                .ifPresent(other -> {
                    throw new BadRequestException(cashback.getCorporateName()
                            + " already has an active reward rule for " + cashback.getOperatorName());
                });
    }

    private Client requireCorporate(String corporateId) {
        Client corporate = clientService.getById(corporateId);
        if (corporate.getClientType() != Client.ClientType.CORPORATE) {
            throw new BadRequestException("A reward rule is only for a corporate");
        }
        if (corporate.getStatus() != Client.ClientStatus.ACTIVE && corporate.getStatus() != Client.ClientStatus.PENDING) {
            throw new BadRequestException(corporate.getClientName() + " is not available for a reward rule");
        }
        return corporate;
    }

    private void record(UUID cashbackId, CashbackLog.Action action, String summary, Actor actor) {
        CashbackLog entry = new CashbackLog();
        entry.setCashbackId(cashbackId);
        entry.setAction(action);
        entry.setSummary(summary.length() > 500 ? summary.substring(0, 497) + "..." : summary);
        entry.setActorUserId(actor.userId());
        entry.setActorName(actor.name());
        logRepository.save(entry);
    }

    private static String describe(Cashback cashback) {
        String corporate = cashback.getCorporateCashback().toPlainString() + "% corporate";
        if (!cashback.isAgentSplit()) {
            return corporate + ".";
        }
        return corporate + ", " + cashback.getAgentCashback().toPlainString() + "% salesperson, "
                + cashback.getTotalCashback().toPlainString() + "% total.";
    }

    private static BigDecimal percent(BigDecimal value, String label) {
        if (value == null) {
            throw new BadRequestException("Enter a " + label.toLowerCase() + " percent");
        }
        if (value.stripTrailingZeros().scale() > 3) {
            throw new BadRequestException(label + " percent can have at most 3 decimal places");
        }
        if (value.compareTo(BigDecimal.ZERO) <= 0 || value.compareTo(HUNDRED) > 0) {
            throw new BadRequestException(label + " percent must be greater than 0 and at most 100");
        }
        return value.setScale(3, RoundingMode.HALF_UP);
    }

    public record NewCashback(
            UUID categoryId, String operatorId, String operatorName, String corporateId,
            BigDecimal corporateCashback, boolean agentSplit, BigDecimal agentCashback) {
    }

    public record Actor(String userId, String name) {
    }
}
