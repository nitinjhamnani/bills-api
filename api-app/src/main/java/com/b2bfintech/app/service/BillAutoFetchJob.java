package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillFetch;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.repository.ClientRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Once a day (default 8:00 PM IST), fetches managed bills whose next fetch day has arrived.
 * Multi-instance safe via atomic JPQL row claiming, and skips inactive/terminated corporates.
 * {@code BILLING_AUTO_FETCH_ENABLED} keeps automatic runs off until turned on.
 */
@Component
public class BillAutoFetchJob {

    private static final Logger log = LoggerFactory.getLogger(BillAutoFetchJob.class);
    private static final int BATCH = 25;

    private final BillRepository billRepository;
    private final BillFetchResolutionService fetchResolutionService;
    private final ClientRepository clientRepository;
    private final boolean enabled;
    private final int maxBatches;

    @Autowired
    public BillAutoFetchJob(
            BillRepository billRepository,
            BillFetchResolutionService fetchResolutionService,
            ClientRepository clientRepository,
            @Value("${app.billing.auto-fetch.enabled:false}") boolean enabled,
            @Value("${app.billing.auto-fetch.max-batches:100}") int maxBatches) {
        this.billRepository = billRepository;
        this.fetchResolutionService = fetchResolutionService;
        this.clientRepository = clientRepository;
        this.enabled = enabled;
        this.maxBatches = Math.max(1, maxBatches);
    }

    @Scheduled(cron = "${app.billing.auto-fetch.cron:0 0 20 * * *}", zone = "Asia/Kolkata")
    public void fetchDueBills() {
        if (!enabled) {
            return;
        }
        RunSummary summary = runSweep(LocalDate.now(BillFetchCycle.INDIA));
        log.info("Daily bill auto-fetch finished: processed={}, skippedPeer={}, deferredInactive={}, disabledTerminated={}, failed={}",
                summary.processed(), summary.skippedPeer(), summary.deferredInactive(),
                summary.disabledTerminated(), summary.failed());
    }

    /** Explicit admin/scheduler trigger that runs one daily sweep for today's ready bills. */
    public RunSummary runNow() {
        RunSummary summary = runSweep(LocalDate.now(BillFetchCycle.INDIA));
        log.info("Manual/scheduler bill auto-fetch finished: processed={}, skippedPeer={}, deferredInactive={}, disabledTerminated={}, failed={}",
                summary.processed(), summary.skippedPeer(), summary.deferredInactive(),
                summary.disabledTerminated(), summary.failed());
        return summary;
    }

    RunSummary runSweep(LocalDate today) {
        int processed = 0;
        int skippedPeer = 0;
        int deferredInactive = 0;
        int disabledTerminated = 0;
        int failed = 0;
        Set<String> seenInRun = new HashSet<>();

        for (int round = 0; round < maxBatches; round++) {
            List<String> ids = billRepository.findReadyForAutoFetch(
                    today, BillFetch.BillStatus.FAILED, BillFetch.FetchStatus.FAILED, PageRequest.of(0, BATCH));
            if (ids.isEmpty()) {
                break;
            }
            Map<String, Bill> billsById = billRepository.findAllById(ids).stream()
                    .collect(Collectors.toMap(Bill::getId, Function.identity(), (left, right) -> left));
            Map<String, Client.ClientStatus> corpStatuses = clientRepository == null
                    ? Map.of()
                    : clientRepository.findAllById(
                                    billsById.values().stream().map(Bill::getClientId).toList())
                            .stream()
                            .collect(Collectors.toMap(Client::getId, Client::getStatus, (left, right) -> left));

            boolean advancedAny = false;
            for (String id : ids) {
                if (!seenInRun.add(id)) {
                    continue;
                }
                advancedAny = true;
                Bill bill = billsById.get(id);
                if (bill == null || !bill.isAutoFetchEnabled()) {
                    continue;
                }
                if (bill.getSourceType() == Bill.SourceType.CORP && !corpStatuses.isEmpty()) {
                    Client.ClientStatus status = corpStatuses.get(bill.getClientId());
                    if (status == Client.ClientStatus.TERMINATED) {
                        fetchResolutionService.disableAutomationForTerminated(bill);
                        disabledTerminated++;
                        continue;
                    }
                    if (status != null && status != Client.ClientStatus.ACTIVE) {
                        fetchResolutionService.defer(bill, today.plusDays(1));
                        deferredInactive++;
                        continue;
                    }
                }
                if (!fetchResolutionService.claimForAutoFetch(bill, today)) {
                    skippedPeer++;
                    continue;
                }
                try {
                    fetchResolutionService.autoFetch(bill, today);
                    processed++;
                } catch (RuntimeException ex) {
                    failed++;
                    log.warn("Auto-fetch failed for bill {}", bill.getId(), ex);
                    fetchResolutionService.defer(bill, today.plusDays(1));
                }
            }
            if (!advancedAny || ids.size() < BATCH) {
                break;
            }
        }
        return new RunSummary(today.toString(), processed, skippedPeer, deferredInactive, disabledTerminated, failed);
    }

    public record RunSummary(
            String runDate,
            int processed,
            int skippedPeer,
            int deferredInactive,
            int disabledTerminated,
            int failed) {
    }
}
