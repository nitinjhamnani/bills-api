package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillFetch;
import com.b2bfintech.billing.entity.BillPaymentLog;
import com.b2bfintech.billing.repository.BillFetchRepository;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.spi.BillingProvider;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.repository.BranchRepository;
import com.b2bfintech.organisation.repository.ClientRepository;
import com.b2bfintech.organisation.service.CategoryEnablementService;
import com.b2bfintech.platform.repository.BbpsCategoryRepository;
import com.b2bfintech.platform.repository.CategoryOperatorRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BillAutoFetchAndAutoPayTest {

    @Test
    void multiInstanceAtomicClaimSkipsPeerClaimedAndTerminatedCorporateBillsWithoutCallingProvider() {
        BillRepository billRepository = mock(BillRepository.class);
        BillFetchResolutionService fetchService = mock(BillFetchResolutionService.class);
        ClientRepository clientRepository = mock(ClientRepository.class);

        LocalDate today = LocalDate.of(2026, 12, 1);

        Bill activeClaimedElsewhere = new Bill();
        activeClaimedElsewhere.setBillId("BILL000001");
        activeClaimedElsewhere.setSourceType(Bill.SourceType.CORP);
        activeClaimedElsewhere.setSourceId("COACT001");
        activeClaimedElsewhere.setAutoFetchEnabled(true);

        Bill terminatedCorpBill = new Bill();
        terminatedCorpBill.setBillId("BILL000002");
        terminatedCorpBill.setSourceType(Bill.SourceType.CORP);
        terminatedCorpBill.setSourceId("COTRM002");
        terminatedCorpBill.setAutoFetchEnabled(true);

        Bill suspendedCorpBill = new Bill();
        suspendedCorpBill.setBillId("BILL000003");
        suspendedCorpBill.setSourceType(Bill.SourceType.CORP);
        suspendedCorpBill.setSourceId("COSUS003");
        suspendedCorpBill.setAutoFetchEnabled(true);

        Client activeCorp = new Client();
        activeCorp.setId("COACT001");
        activeCorp.setStatus(Client.ClientStatus.ACTIVE);

        Client terminatedCorp = new Client();
        terminatedCorp.setId("COTRM002");
        terminatedCorp.setStatus(Client.ClientStatus.TERMINATED);

        Client suspendedCorp = new Client();
        suspendedCorp.setId("COSUS003");
        suspendedCorp.setStatus(Client.ClientStatus.SUSPENDED);

        when(billRepository.findReadyForAutoFetch(eq(today), any(), any(), any()))
                .thenReturn(List.of("BILL000001", "BILL000002", "BILL000003"));
        when(billRepository.findAllById(any()))
                .thenReturn(List.of(activeClaimedElsewhere, terminatedCorpBill, suspendedCorpBill));
        when(clientRepository.findAllById(any()))
                .thenReturn(List.of(activeCorp, terminatedCorp, suspendedCorp));
        when(fetchService.claimForAutoFetch(activeClaimedElsewhere, today)).thenReturn(false);

        BillAutoFetchJob job = new BillAutoFetchJob(billRepository, fetchService, clientRepository, true, 10);
        BillAutoFetchJob.RunSummary summary = job.runSweep(today);

        assertEquals(0, summary.processed());
        assertEquals(1, summary.skippedPeer());
        assertEquals(1, summary.disabledTerminated());
        assertEquals(1, summary.deferredInactive());
        verify(fetchService, never()).autoFetch(any(), any());
        verify(fetchService).disableAutomationForTerminated(terminatedCorpBill);
        verify(fetchService).defer(suspendedCorpBill, today.plusDays(1));
    }

    @Test
    void autoPayLogsAutoPaySkippedInActivityTimelineWhenWalletBalanceIsShort() {
        BillRepository billRepository = mock(BillRepository.class);
        BillFetchRepository billFetchRepository = mock(BillFetchRepository.class);
        BillingProvider billingProvider = mock(BillingProvider.class);
        BillActivityLogService activityLogService = mock(BillActivityLogService.class);
        CategoryOperatorRepository operatorRepository = mock(CategoryOperatorRepository.class);
        BillGenerationDayService generationDayService = mock(BillGenerationDayService.class);
        ClientPaymentService clientPaymentService = mock(ClientPaymentService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<ClientPaymentService> paymentProvider = mock(ObjectProvider.class);
        when(paymentProvider.getIfAvailable()).thenReturn(clientPaymentService);

        BillFetchResolutionService service = new BillFetchResolutionService(
                billRepository, billFetchRepository, billingProvider, activityLogService,
                operatorRepository, generationDayService, new ObjectMapper(), paymentProvider, null);

        BillFetch previousUnpaid = new BillFetch();
        previousUnpaid.setBillFetchId(UUID.randomUUID());
        previousUnpaid.setFetchStatus(BillFetch.FetchStatus.SUCCESS);
        previousUnpaid.setBillStatus(BillFetch.BillStatus.DUE);
        previousUnpaid.setBillPaymentStatus(BillFetch.PaymentStatus.PENDING);
        previousUnpaid.setBillAmount(new BigDecimal("850.00"));
        previousUnpaid.setBillGeneratedDate(LocalDate.of(2026, 10, 16));

        Bill bill = new Bill();
        bill.setBillId("BILL000010");
        bill.setSourceType(Bill.SourceType.CORP);
        bill.setSourceId("COABC123");
        bill.setUserId("BRU001");
        bill.setAutoPayEnabled(true);
        bill.setAutoPayEnabledBy("CAD001");
        bill.setAutoFetchEnabled(true);
        bill.setCategoryId(UUID.randomUUID());
        bill.setCategoryName("Electricity");
        bill.setOperatorId("MSEDC0000MAH01");
        bill.setOperatorName("MSEDCL");
        bill.setPrimaryParamValue("1234567890");
        bill.setCustomerMobile("9876543210");
        bill.setLatestFetch(previousUnpaid);

        String branchxDueBody = """
                {
                  "status": "SUCCESS",
                  "billAmount": "1250.00",
                  "billdate": "2026-11-16",
                  "duedate": "2026-12-05",
                  "customerName": "Acme HQ"
                }
                """;
        when(billingProvider.fetchBillHttp(any()))
                .thenReturn(new BillingProvider.HttpBillFetch(200, branchxDueBody));
        UUID savedFetchId = UUID.randomUUID();
        when(billFetchRepository.save(any())).thenAnswer(inv -> {
            BillFetch f = inv.getArgument(0);
            f.setBillFetchId(savedFetchId);
            return f;
        });
        doThrow(new BadRequestException("Insufficient wallet balance: available 400.00, required 1250.00"))
                .when(clientPaymentService).payDue("COABC123", savedFetchId, "CAD001");

        service.fetchAndResolve(bill);

        verify(billFetchRepository).markUnsettled(previousUnpaid.getBillFetchId());
        verify(clientPaymentService).payDue("COABC123", savedFetchId, "CAD001");
        verify(activityLogService).log(
                eq("BILL000010"),
                eq(null),
                eq(BillPaymentLog.EventType.AUTO_PAY_SKIPPED),
                contains("Insufficient wallet balance"),
                eq("CAD001"));
    }

    @Test
    void enablingAutoPayAutomaticallyEnsuresAutoFetchIsOnAndRecordsEnablingActor() {
        BillRepository billRepository = mock(BillRepository.class);
        CategoryEnablementService categoryEnablementService = mock(CategoryEnablementService.class);
        BillFetchResolutionService fetchResolutionService = mock(BillFetchResolutionService.class);
        AsyncBillFetch asyncBillFetch = mock(AsyncBillFetch.class);
        BillActivityLogService activityLogService = mock(BillActivityLogService.class);
        ClientAccountGuard clientAccountGuard = mock(ClientAccountGuard.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<com.b2bfintech.common.spi.bbps.BbpsProvider> billProviders = mock(ObjectProvider.class);
        BbpsCategoryRepository categoryRepository = mock(BbpsCategoryRepository.class);
        BranchRepository branchRepository = mock(BranchRepository.class);

        ManagedBillService service = new ManagedBillService(
                billRepository, categoryEnablementService, fetchResolutionService, asyncBillFetch,
                activityLogService, new ObjectMapper(), clientAccountGuard, billProviders,
                categoryRepository, branchRepository);

        Bill bill = new Bill();
        bill.setBillId("BILL000099");
        bill.setSourceType(Bill.SourceType.CORP);
        bill.setSourceId("COABC123");
        bill.setUserId("BRU001");
        bill.setAutoFetchEnabled(false);
        bill.setAutoPayEnabled(false);

        when(billRepository.findById("BILL000099")).thenReturn(Optional.of(bill));

        Bill updated = service.configureAutomation("COABC123", "BILL000099", false, true, "CAD001");

        assertTrue(updated.isAutoFetchEnabled());
        assertTrue(updated.isAutoPayEnabled());
        assertEquals("CAD001", updated.getAutoPayEnabledBy());
        verify(billRepository).updateAutomation("BILL000099", "COABC123", true, true, "CAD001");
    }
}
