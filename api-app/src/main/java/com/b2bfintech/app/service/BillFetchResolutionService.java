package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillFetch;
import com.b2bfintech.billing.entity.BillPaymentLog;
import com.b2bfintech.billing.provider.branchx.BranchXMapper;
import com.b2bfintech.billing.repository.BillFetchRepository;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.common.spi.BillFetchFailedException;
import com.b2bfintech.common.spi.BillingProvider;
import com.b2bfintech.common.spi.bbps.BbpsProvider;
import com.b2bfintech.platform.repository.CategoryOperatorRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Saves a fetch only when the provider returns HTTP 200. Any other status leaves the bill as it
 * was, with no fetch row. Provider HTTPS calls execute strictly outside DB transactions.
 */
@Service
public class BillFetchResolutionService {

    private static final Logger log = LoggerFactory.getLogger(BillFetchResolutionService.class);

    private final BillRepository billRepository;
    private final BillFetchRepository billFetchRepository;
    private final BillingProvider billingProvider;
    private final BillActivityLogService activityLogService;
    private final CategoryOperatorRepository operatorRepository;
    private final BillGenerationDayService generationDays;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<ClientPaymentService> clientPaymentServiceProvider;
    private final TransactionTemplate txTemplate;
    private final TransactionTemplate newTransaction;

    @Autowired
    public BillFetchResolutionService(
            BillRepository billRepository, BillFetchRepository billFetchRepository,
            BillingProvider billingProvider, BillActivityLogService activityLogService,
            CategoryOperatorRepository operatorRepository, BillGenerationDayService generationDays,
            ObjectMapper objectMapper,
            ObjectProvider<ClientPaymentService> clientPaymentServiceProvider,
            PlatformTransactionManager transactionManager) {
        this.billRepository = billRepository;
        this.billFetchRepository = billFetchRepository;
        this.billingProvider = billingProvider;
        this.activityLogService = activityLogService;
        this.operatorRepository = operatorRepository;
        this.generationDays = generationDays;
        this.objectMapper = objectMapper;
        this.clientPaymentServiceProvider = clientPaymentServiceProvider;
        if (transactionManager != null) {
            this.txTemplate = new TransactionTemplate(transactionManager);
            this.newTransaction = new TransactionTemplate(transactionManager);
            this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        } else {
            this.txTemplate = null;
            this.newTransaction = null;
        }
    }

    public BillFetchResolutionService(
            BillRepository billRepository, BillFetchRepository billFetchRepository,
            BillingProvider billingProvider, BillActivityLogService activityLogService,
            CategoryOperatorRepository operatorRepository, ObjectMapper objectMapper,
            ObjectProvider<ClientPaymentService> clientPaymentServiceProvider,
            PlatformTransactionManager transactionManager) {
        this(billRepository, billFetchRepository, billingProvider, activityLogService,
                operatorRepository, null, objectMapper, clientPaymentServiceProvider, transactionManager);
    }

    /** Reads the current due bill and does not save it. Settlement uses this so a check cannot open a new cycle. */
    public BillingProvider.FetchedBill fetchCurrent(Bill bill) {
        return billingProvider.fetchBill(commandOrThrow(bill));
    }

    /** Calls the provider for the checker and returns what it said. Nothing is saved. */
    public ProviderCheck checkCurrent(Bill bill) {
        BbpsProvider.BillFetchCommand command;
        try {
            command = commandOrThrow(bill);
        } catch (BillFetchFailedException ex) {
            return new ProviderCheck(null, null, null, ex.getMessage());
        }
        BillingProvider.HttpBillFetch http = billingProvider.fetchBillHttp(command);
        if (http.statusCode() != 200) {
            return new ProviderCheck(http.statusCode(), http.body(), null, "The provider returned HTTP " + http.statusCode());
        }
        try {
            BillingProvider.FetchedBill fetched = BranchXMapper.bill(objectMapper.readTree(http.body() == null ? "" : http.body()));
            return new ProviderCheck(http.statusCode(), http.body(), fetched.amount(), null);
        } catch (BillFetchFailedException | JsonProcessingException ex) {
            return new ProviderCheck(http.statusCode(), http.body(), null, ex.getMessage());
        }
    }

    /** {@code amount} is null when the response had no bill amount. {@code error} explains why. */
    public record ProviderCheck(Integer httpStatus, String body, java.math.BigDecimal amount, String error) {
    }

    public Bill fetchAndResolve(Bill bill) {
        try {
            BbpsProvider.BillFetchCommand command = commandFor(bill);
            if (command == null) {
                remember(bill, LocalDate.now(BillFetchCycle.INDIA).plusDays(1));
                return bill;
            }
            MDC.put("billId", bill.getId());
            BillingProvider.HttpBillFetch http = billingProvider.fetchBillHttp(command);
            if (http.statusCode() != 200) {
                log.info("Bill {} fetch returned HTTP {} and was not stored", bill.getId(), http.statusCode());
                remember(bill, LocalDate.now(BillFetchCycle.INDIA).plusDays(1));
                return bill;
            }
            return storeFetch(bill, http.body());
        } finally {
            MDC.remove("billId");
        }
    }

    /**
     * Atomically claims {@code bill} for today's scheduled run by parking {@code next_fetch_on = tomorrow}
     * before any network call. Returns {@code false} if another instance already claimed or updated it.
     */
    public boolean claimForAutoFetch(Bill bill, LocalDate today) {
        LocalDate tomorrow = today.plusDays(1);
        int updated = inTx(() -> billRepository.claimForAutoFetch(bill.getId(), today, tomorrow));
        if (updated == 1) {
            bill.setNextFetchOn(tomorrow);
            return true;
        }
        return false;
    }

    /** Disables both auto-fetch and auto-pay when the owning corporate has been terminated. */
    public void disableAutomationForTerminated(Bill bill) {
        inTx(() -> {
            billRepository.updateAutomation(bill.getId(), bill.getClientId(), false, false, null);
            return null;
        });
        bill.setAutoFetchEnabled(false);
        bill.setAutoPayEnabled(false);
        bill.setAutoPayEnabledBy(null);
    }

    /**
     * One scheduled attempt. A bill still inside its cycle is not sent to the provider.
     * The same bill date does not create a second fetch row, and if the biller is a day late
     * generating the new month's bill, checks again tomorrow instead of skipping a month.
     */
    public void autoFetch(Bill bill, LocalDate today) {
        LocalDate hold = BillFetchCycle.holdUntil(bill.getLatestFetch(), today);
        if (hold != null && hold.isAfter(today)) {
            remember(bill, hold);
            return;
        }
        try {
            BbpsProvider.BillFetchCommand command = commandFor(bill);
            if (command == null) {
                remember(bill, today.plusDays(1));
                return;
            }
            MDC.put("billId", bill.getId());
            BillingProvider.HttpBillFetch http = billingProvider.fetchBillHttp(command);
            if (http.statusCode() != 200) {
                log.info("Bill {} fetch returned HTTP {} and was not stored", bill.getId(), http.statusCode());
                remember(bill, today.plusDays(1));
                return;
            }
            try {
                BillingProvider.FetchedBill fetched = BranchXMapper.bill(
                        objectMapper.readTree(http.body() == null ? "" : http.body()));
                LocalDate generated = dateOrNull(fetched.billDate());
                if (BillFetchCycle.sameCycle(bill.getLatestFetch(), generated)) {
                    remember(bill, BillFetchCycle.nextLookForSameCycle(generated, today));
                    return;
                }
            } catch (BillFetchFailedException | JsonProcessingException ex) {
                storeFetch(bill, http.body());
                return;
            }
            storeFetch(bill, http.body());
        } finally {
            MDC.remove("billId");
        }
    }

    private BbpsProvider.BillFetchCommand commandFor(Bill bill) {
        try {
            return commandOrThrow(bill);
        } catch (BillFetchFailedException ex) {
            log.info("Bill {} was not fetched: {}", bill.getId(), ex.getMessage());
            return null;
        }
    }

    private BbpsProvider.BillFetchCommand commandOrThrow(Bill bill) {
        String operatorId = bill.getOperatorId();
        if (operatorId == null || operatorId.isBlank()) {
            String resolved = operatorRepository.findActiveByCategory(bill.getCategoryId()).stream()
                    .filter(operator -> bill.getOperatorName().equals(operator.operatorName()))
                    .map(operator -> operator.operatorId())
                    .findFirst()
                    .orElse(null);
            if (resolved != null && !resolved.isBlank()) {
                operatorId = resolved;
                bill.setOperatorId(resolved);
                String billId = bill.getId();
                inTx(() -> billRepository.backfillOperatorId(billId, resolved));
            }
        }
        if (operatorId == null || operatorId.isBlank()) {
            throw new BillFetchFailedException("Bill is not linked to a provider biller", false);
        }
        String mobile = bill.getCustomerMobileNumber();
        if (mobile == null || mobile.isBlank()) {
            throw new BillFetchFailedException("Enter the mobile number for this bill before it can be fetched", true);
        }
        String clientRefId = "BF-" + bill.getId() + "-" + Instant.now().toEpochMilli();
        return new BbpsProvider.BillFetchCommand(
                operatorId, bill.getCategoryName(), bill.getPrimaryParamValue(), readParameters(bill),
                mobile, bill.getCustomerName(), clientRefId);
    }

    private Bill storeFetch(Bill bill, String body) {
        BillFetch fetch = new BillFetch();
        fetch.setBillId(bill.getId());
        fetch.setFetchedOn(Instant.now());
        fetch.setFetchProvider(bill.getProviderCode() == null ? "BRANCHX" : bill.getProviderCode());
        fetch.setFetchSnapshotJson(jsonOrNull(body));
        try {
            BillingProvider.FetchedBill fetched = BranchXMapper.bill(objectMapper.readTree(body == null ? "" : body));
            boolean due = fetched.amount() != null && fetched.amount().signum() > 0;
            LocalDate generated = dateOrNull(fetched.billDate());
            LocalDate dueDate = dateOrNull(fetched.dueDate());
            fetch.setBillAmount(fetched.amount());
            fetch.setBillCycle(blankToNull(fetched.billPeriod()));
            fetch.setBillDueDate(dueDate);
            fetch.setBillGeneratedDate(generated);
            fetch.setBillConsumerName(blankToNull(fetched.customerName()));
            fetch.setBillStatus(due ? BillFetch.BillStatus.DUE : BillFetch.BillStatus.PAID);
            fetch.setBillPaymentStatus(due ? BillFetch.PaymentStatus.PENDING : BillFetch.PaymentStatus.PAID);
            fetch.setFetchStatus(BillFetch.FetchStatus.SUCCESS);
            fetch.setFetchRemarks(due
                    ? "Fetched Successfully"
                    : "The biller reports this period is already paid");
            LocalDate today = LocalDate.now(BillFetchCycle.INDIA);
            BillFetch previous = bill.getLatestFetch();
            boolean replace = BillFetchCycle.replacesUnpaid(previous, due, generated);
            LocalDate nextFetch = due ? BillFetchCycle.nextCycle(generated, dueDate, today) : today.plusDays(1);
            BillFetch savedFetch = inTx(() -> {
                if (replace && previous.getBillFetchId() != null) {
                    billFetchRepository.markUnsettled(previous.getBillFetchId());
                }
                BillFetch persisted = billFetchRepository.save(fetch);
                billRepository.updateLatestFetch(bill.getId(), persisted, bill.getOperatorId());
                billRepository.updateNextFetchOn(bill.getId(), nextFetch);
                bill.setLatestFetch(persisted);
                bill.setNextFetchOn(nextFetch);
                activityLogService.log(bill.getId(), null, BillPaymentLog.EventType.FETCH_SUCCESS,
                        due ? "Fetched - due Rs." + fetched.amount() : "The biller reports this period is already paid", null);
                return persisted;
            });
            if (generationDays != null) {
                generationDays.record(bill, generated);
            }
            if (due && bill.isAutoPayEnabled() && bill.getSourceType() == Bill.SourceType.CORP) {
                ClientPaymentService paymentService = clientPaymentServiceProvider.getIfAvailable();
                if (paymentService != null) {
                    String clientId = bill.getClientId();
                    UUID fetchId = savedFetch.getBillFetchId();
                    String actorId = (bill.getAutoPayEnabledBy() != null && !bill.getAutoPayEnabledBy().isBlank())
                            ? bill.getAutoPayEnabledBy()
                            : bill.getUserId();
                    String billId = bill.getId();
                    try {
                        inNewTx(() -> paymentService.payDue(clientId, fetchId, actorId));
                        savedFetch.setBillPaymentStatus(BillFetch.PaymentStatus.PAID);
                    } catch (RuntimeException autoPayEx) {
                        String reason = autoPayEx.getMessage() == null || autoPayEx.getMessage().isBlank()
                                ? "Payment could not be completed"
                                : autoPayEx.getMessage();
                        log.info("Auto-pay skipped for bill {}: {}", billId, reason);
                        try {
                            inNewTx(() -> activityLogService.log(
                                    billId,
                                    null,
                                    BillPaymentLog.EventType.AUTO_PAY_SKIPPED,
                                    abbreviate("Auto-pay skipped — " + reason),
                                    actorId));
                        } catch (RuntimeException logEx) {
                            log.warn("Could not record auto-pay skip log for bill {}", billId, logEx);
                        }
                    }
                }
            }
        } catch (BillFetchFailedException | JsonProcessingException ex) {
            boolean permanent = ex instanceof BillFetchFailedException failed && failed.isPermanent();
            String remarks = ex instanceof BillFetchFailedException failed ? failed.getMessage() : "The provider response could not be read";
            fetch.setBillStatus(permanent ? BillFetch.BillStatus.FAILED : BillFetch.BillStatus.PENDING);
            fetch.setBillPaymentStatus(BillFetch.PaymentStatus.PENDING);
            fetch.setFetchStatus(BillFetch.FetchStatus.FAILED);
            fetch.setFetchRemarks(abbreviate(remarks));
            LocalDate nextFetch = permanent ? null : LocalDate.now(BillFetchCycle.INDIA).plusDays(1);
            inTx(() -> {
                BillFetch persisted = billFetchRepository.save(fetch);
                billRepository.updateLatestFetch(bill.getId(), persisted, bill.getOperatorId());
                billRepository.updateNextFetchOn(bill.getId(), nextFetch);
                bill.setLatestFetch(persisted);
                bill.setNextFetchOn(nextFetch);
                activityLogService.log(
                        bill.getId(),
                        null,
                        permanent ? BillPaymentLog.EventType.FETCH_FAILED_PERMANENT : BillPaymentLog.EventType.FETCH_FAILED_TRANSIENT,
                        abbreviate(remarks),
                        null);
                return persisted;
            });
        }
        return bill;
    }

    /** Moves a failed or deferred automatic attempt to {@code day} so the run does not retry immediately. */
    public void defer(Bill bill, LocalDate day) {
        remember(bill, day);
    }

    private void remember(Bill bill, LocalDate day) {
        inTx(() -> {
            billRepository.updateNextFetchOn(bill.getId(), day);
            return null;
        });
        bill.setNextFetchOn(day);
    }

    private <T> T inTx(Supplier<T> action) {
        if (txTemplate == null) {
            return action.get();
        }
        return txTemplate.execute(status -> action.get());
    }

    private void inNewTx(Runnable action) {
        if (newTransaction == null) {
            action.run();
            return;
        }
        newTransaction.executeWithoutResult(status -> action.run());
    }

    private Map<String, String> readParameters(Bill bill) {
        if (bill.getFetchParameters() == null || bill.getFetchParameters().isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(bill.getFetchParameters(), new TypeReference<>() {});
        } catch (Exception ex) {
            log.warn("Could not read stored bill parameters for {}", bill.getId(), ex);
            return Map.of();
        }
    }

    private String jsonOrNull(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(body);
            return objectMapper.writeValueAsString(node);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private static LocalDate dateOrNull(String value) {
        if (value == null || !value.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return null;
        }
        return LocalDate.parse(value);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String abbreviate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 500 ? value : value.substring(0, 500);
    }
}
