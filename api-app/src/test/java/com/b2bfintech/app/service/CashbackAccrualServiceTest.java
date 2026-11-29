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
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CashbackAccrualServiceTest {

    @Test
    void splitWritesCorporateAndAgentRowsAtTheRulePercent() {
        CashbackService cashbacks = mock(CashbackService.class);
        CashbackPaymentRepository payments = mock(CashbackPaymentRepository.class);
        ClientService clients = mock(ClientService.class);
        AppUserRepository users = mock(AppUserRepository.class);
        CashbackAccrualService service = new CashbackAccrualService(cashbacks, payments, clients, users);

        BillPayment payment = paid("COIII893", "Payvitt", new BigDecimal("1000.00"));
        Bill bill = new Bill();
        bill.setOperatorId("BESCOM000KAR01");
        Cashback rule = rule(true, new BigDecimal("1.500"), new BigDecimal("0.500"));
        Client corporate = mock(Client.class);
        AppUser salesperson = new AppUser();
        salesperson.setUserId("SL0001");
        salesperson.setName("Ravi Shah");
        salesperson.setActive(true);
        salesperson.setUserType(AppUser.UserType.ORG_SALES);
        when(payments.existsByBillPaymentId(payment.getId())).thenReturn(false);
        when(cashbacks.liveFor("COIII893", "BESCOM000KAR01")).thenReturn(Optional.of(rule));
        when(clients.getById("COIII893")).thenReturn(corporate);
        when(corporate.getSalesUserId()).thenReturn("SL0001");
        when(users.findById("SL0001")).thenReturn(Optional.of(salesperson));

        service.record(payment, bill);

        ArgumentCaptor<CashbackPayment> saved = ArgumentCaptor.forClass(CashbackPayment.class);
        verify(payments, org.mockito.Mockito.times(2)).save(saved.capture());
        List<CashbackPayment> rows = saved.getAllValues();
        assertEquals(CashbackPayment.PayeeType.CORPORATE, rows.get(0).getPayeeType());
        assertEquals(new BigDecimal("15.00"), rows.get(0).getCashbackAmount());
        assertEquals("Payvitt", rows.get(0).getPayeeName());
        assertEquals(CashbackPayment.PayeeType.AGENT, rows.get(1).getPayeeType());
        assertEquals(new BigDecimal("5.00"), rows.get(1).getCashbackAmount());
        assertEquals("Ravi Shah", rows.get(1).getPayeeName());
        assertEquals("SL0001", rows.get(1).getAgentUserId());
        assertEquals(CashbackPayment.PaymentStatus.PENDING, rows.get(0).getPaymentStatus());
    }

    @Test
    void noLiveRuleWritesNothing() {
        CashbackService cashbacks = mock(CashbackService.class);
        CashbackPaymentRepository payments = mock(CashbackPaymentRepository.class);
        CashbackAccrualService service = new CashbackAccrualService(
                cashbacks, payments, mock(ClientService.class), mock(AppUserRepository.class));
        BillPayment payment = paid("COIII893", "Payvitt", new BigDecimal("100.00"));
        Bill bill = new Bill();
        bill.setOperatorId("BESCOM000KAR01");
        when(payments.existsByBillPaymentId(payment.getId())).thenReturn(false);
        when(cashbacks.liveFor("COIII893", "BESCOM000KAR01")).thenReturn(Optional.empty());

        service.record(payment, bill);

        verify(payments, never()).save(org.mockito.ArgumentMatchers.any());
    }

    private static BillPayment paid(String corpId, String corpName, BigDecimal amount) {
        BillPayment payment = new BillPayment();
        payment.setId(UUID.randomUUID());
        payment.setCorpId(corpId);
        payment.setCorpName(corpName);
        payment.setBillAmount(amount);
        payment.setCorpPaymentOn(Instant.parse("2026-11-29T10:00:00Z"));
        return payment;
    }

    private static Cashback rule(boolean split, BigDecimal corporate, BigDecimal agent) {
        Cashback rule = new Cashback();
        rule.setCorporateId("COIII893");
        rule.setCorporateName("Payvitt");
        rule.setAgentSplit(split);
        rule.setCorporateCashback(corporate);
        rule.setAgentCashback(agent);
        rule.setAgentName("Ravi");
        return rule;
    }
}
