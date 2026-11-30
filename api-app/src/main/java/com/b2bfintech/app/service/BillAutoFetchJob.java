package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillFetch;
import com.b2bfintech.billing.repository.BillRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/**
 * Once a day, fetches managed bills whose next fetch day has arrived.
 * Each bill is called at most once. {@code BILLING_AUTO_FETCH_ENABLED} keeps the run off until it is turned on.
 */
@Component
public class BillAutoFetchJob {

    private static final Logger log = LoggerFactory.getLogger(BillAutoFetchJob.class);
    private static final int BATCH = 25;

    private final BillRepository billRepository;
    private final BillFetchResolutionService fetchResolutionService;
    private final boolean enabled;

    public BillAutoFetchJob(
            BillRepository billRepository,
            BillFetchResolutionService fetchResolutionService,
            @Value("${app.billing.auto-fetch.enabled:false}") boolean enabled) {
        this.billRepository = billRepository;
        this.fetchResolutionService = fetchResolutionService;
        this.enabled = enabled;
    }

    @Scheduled(cron = "${app.billing.auto-fetch.cron:0 0 2 * * *}", zone = "Asia/Kolkata")
    public void fetchDueBills() {
        if (!enabled) {
            return;
        }
        LocalDate today = LocalDate.now(BillFetchCycle.INDIA);
        for (int round = 0; round < 40; round++) {
            List<String> ids = billRepository.findReadyForAutoFetch(
                    today, BillFetch.BillStatus.FAILED, BillFetch.FetchStatus.FAILED, PageRequest.of(0, BATCH));
            if (ids.isEmpty()) {
                return;
            }
            for (Bill bill : billRepository.findAllById(ids)) {
                if (!bill.isAutoFetchEnabled()) {
                    continue;
                }
                try {
                    fetchResolutionService.autoFetch(bill, today);
                } catch (RuntimeException ex) {
                    log.warn("Auto-fetch failed for bill {}", bill.getId(), ex);
                    fetchResolutionService.defer(bill, today.plusDays(1));
                }
            }
            if (ids.size() < BATCH) {
                return;
            }
        }
    }
}
