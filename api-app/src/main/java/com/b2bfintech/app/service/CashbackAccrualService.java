package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.entity.CashbackPayment;
import com.b2bfintech.billing.repository.CashbackPaymentRepository;
import com.b2bfintech.organisation.entity.AppUser;
import com.b2bfintech.organisation.entity.Cashback;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.repository.AppUserRepository;
import com.b2bfintech.organisation.service.CashbackService;
import com.b2bfintech.organisation.service.ClientService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Writes the payable cashback when a corporate pays Paytrix. A later biller failure leaves the rows in place. */
@Service
public class CashbackAccrualService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final CashbackService cashbackService;
    private final CashbackPaymentRepository payments;
    private final ClientService clients;
    private final AppUserRepository users;

    public CashbackAccrualService(
            CashbackService cashbackService, CashbackPaymentRepository payments,
            ClientService clients, AppUserRepository users) {
        this.cashbackService = cashbackService;
        this.payments = payments;
        this.clients = clients;
        this.users = users;
    }

    @Transactional
    public void record(BillPayment payment, Bill bill) {
        if (payment == null || payment.getId() == null || bill == null || payments.existsByBillPaymentId(payment.getId())) {
            return;
        }
        cashbackService.liveFor(payment.getCorpId(), bill.getOperatorId()).ifPresent(rule -> write(payment, rule));
    }

    private void write(BillPayment payment, Cashback rule) {
        String corporateName = payment.getCorpName() == null || payment.getCorpName().isBlank()
                ? rule.getCorporateName() : payment.getCorpName();
        add(payment, rule.getCorporateId(), CashbackPayment.PayeeType.CORPORATE, corporateName, null, rule.getCorporateCashback());
        if (!rule.isAgentSplit()) {
            return;
        }
        Client corporate = clients.getById(rule.getCorporateId());
        String salesUserId = corporate.getSalesUserId();
        if (salesUserId == null || salesUserId.isBlank()) {
            return;
        }
        users.findById(salesUserId)
                .filter(AppUser::isActive)
                .filter(user -> user.hasUserType(AppUser.UserType.ORG_SALES))
                .ifPresent(user -> add(
                        payment, rule.getCorporateId(), CashbackPayment.PayeeType.AGENT,
                        user.getName(), user.getUserId(), rule.getAgentCashback()));
    }

    private void add(BillPayment payment, String corporateId, CashbackPayment.PayeeType payeeType,
                     String payeeName, String agentUserId, BigDecimal percent) {
        if (percent == null || payment.getBillAmount() == null) {
            return;
        }
        BigDecimal amount = payment.getBillAmount().multiply(percent).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        if (amount.signum() <= 0) {
            return;
        }
        CashbackPayment row = new CashbackPayment();
        row.setBillPaymentId(payment.getId());
        row.setBillAmount(payment.getBillAmount());
        row.setBillPaidOn(payment.getCorpPaymentOn());
        row.setCorporateId(corporateId);
        row.setPayeeType(payeeType);
        row.setPayeeName(payeeName);
        row.setAgentUserId(agentUserId);
        row.setCashbackPercent(percent);
        row.setCashbackAmount(amount);
        row.setPaymentStatus(CashbackPayment.PaymentStatus.PENDING);
        payments.save(row);
    }
}
