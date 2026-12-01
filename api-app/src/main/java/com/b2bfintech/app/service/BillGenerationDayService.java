package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillGenerationDay;
import com.b2bfintech.billing.repository.BillGenerationDayRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.Locale;

/** Remembers the distinct generation day of each category and operator. */
@Service
public class BillGenerationDayService {

    private final BillGenerationDayRepository repository;
    private final TransactionTemplate newTransaction;

    @Autowired
    public BillGenerationDayService(BillGenerationDayRepository repository, PlatformTransactionManager transactionManager) {
        this.repository = repository;
        if (transactionManager != null) {
            TransactionTemplate template = new TransactionTemplate(transactionManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.newTransaction = template;
        } else {
            this.newTransaction = null;
        }
    }

    /** Stores the day when this category and operator has not been seen on it before. */
    public void record(Bill bill, LocalDate generated) {
        if (bill == null || generated == null || bill.getCategoryId() == null) {
            return;
        }
        String rawOperatorId = bill.getOperatorId();
        if (rawOperatorId == null || rawOperatorId.isBlank()) {
            return;
        }
        String operatorId = rawOperatorId.trim();
        int dayNumber = generated.getDayOfMonth();
        String dayName = dayName(generated);
        if (repository.existsByCategoryIdAndOperatorIdAndDayNumberAndDayName(
                bill.getCategoryId(), operatorId, dayNumber, dayName)) {
            return;
        }
        BillGenerationDay row = new BillGenerationDay();
        row.setCategoryId(bill.getCategoryId());
        row.setCategoryName(bill.getCategoryName() == null ? "" : bill.getCategoryName().trim());
        row.setOperatorId(operatorId);
        row.setOperatorName(bill.getOperatorName() == null ? operatorId : bill.getOperatorName().trim());
        row.setDayNumber(dayNumber);
        row.setDayName(dayName);
        try {
            if (newTransaction != null) {
                newTransaction.executeWithoutResult(status -> repository.saveAndFlush(row));
            } else {
                repository.saveAndFlush(row);
            }
        } catch (DataIntegrityViolationException ex) {
            // Another concurrent fetch stored this category, operator, and day first.
        }
    }

    static String dayName(LocalDate generated) {
        return generated.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    }
}
