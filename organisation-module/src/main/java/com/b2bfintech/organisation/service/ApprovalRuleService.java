package com.b2bfintech.organisation.service;

import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.organisation.entity.ApprovalRule;
import com.b2bfintech.organisation.repository.ApprovalRuleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Configurable maker-checker thresholds per action type (implementation plan &sect;4.2). */
@Service
public class ApprovalRuleService {

    private final ApprovalRuleRepository repository;

    public ApprovalRuleService(ApprovalRuleRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<ApprovalRule> listAll() {
        return repository.findAll();
    }

    @Transactional(readOnly = true)
    public ApprovalRule get(ApprovalRule.ActionType actionType) {
        return repository.findByActionType(actionType)
                .orElseGet(() -> defaultRule(actionType));
    }

    @Transactional
    public ApprovalRule update(ApprovalRule.ActionType actionType, BigDecimal minAmount, int requiredApproverCount) {
        if (requiredApproverCount < 0) {
            throw new BadRequestException("requiredApproverCount cannot be negative");
        }
        BigDecimal normalizedMin = minAmount == null ? BigDecimal.ZERO : minAmount;
        int updated = repository.updateByActionType(actionType, normalizedMin, requiredApproverCount, Instant.now());
        if (updated > 0) {
            return get(actionType);
        }
        ApprovalRule rule = new ApprovalRule();
        rule.setActionType(actionType);
        rule.setMinAmount(normalizedMin);
        rule.setRequiredApproverCount(requiredApproverCount);
        return repository.save(rule);
    }

    /** Does an action of this amount require checker approval at all? */
    @Transactional(readOnly = true)
    public boolean requiresApproval(ApprovalRule.ActionType actionType, BigDecimal amount) {
        ApprovalRule rule = get(actionType);
        return rule.getRequiredApproverCount() > 0 && amount.compareTo(rule.getMinAmount()) >= 0;
    }

    private static ApprovalRule defaultRule(ApprovalRule.ActionType actionType) {
        ApprovalRule rule = new ApprovalRule();
        rule.setActionType(actionType);
        rule.setMinAmount(BigDecimal.ZERO);
        rule.setRequiredApproverCount(1);
        return rule;
    }
}
