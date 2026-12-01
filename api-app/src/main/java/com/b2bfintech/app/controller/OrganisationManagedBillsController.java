package com.b2bfintech.app.controller;

import com.b2bfintech.app.service.BillActivityLogService;
import com.b2bfintech.app.service.BillAutoFetchJob;
import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillFetch;
import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.repository.BillFetchRepository;
import com.b2bfintech.billing.repository.BillPaymentRepository;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.organisation.entity.Branch;
import com.b2bfintech.organisation.repository.AppUserRepository;
import com.b2bfintech.organisation.repository.BranchRepository;
import com.b2bfintech.organisation.repository.ClientRepository;
import com.b2bfintech.app.service.CategoryLabels;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Read-only, tenant-wide view of every client's Managed Bills - lets an organisation user browse
 * (optionally filtered to one client) the same bill/bill-trail/activity-log detail the client
 * itself sees, without any of the create/automation actions (those stay client-owned).
 */
@RestController
@RequestMapping("/api/v1/paytrix/managed-bills")
@PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','MAKER','CHECKER','VIEWER')")
public class OrganisationManagedBillsController {

    private final BillRepository billRepository;
    private final BillFetchRepository billFetchRepository;
    private final BillPaymentRepository billPaymentRepository;
    private final ClientRepository clientRepository;
    private final BillActivityLogService activityLogService;
    private final CategoryLabels categoryLabels;
    private final BranchRepository branchRepository;
    private final AppUserRepository appUserRepository;
    private final BillAutoFetchJob billAutoFetchJob;

    @Autowired
    public OrganisationManagedBillsController(
            BillRepository billRepository,
            BillFetchRepository billFetchRepository,
            BillPaymentRepository billPaymentRepository,
            ClientRepository clientRepository,
            BillActivityLogService activityLogService,
            CategoryLabels categoryLabels,
            BranchRepository branchRepository,
            AppUserRepository appUserRepository,
            BillAutoFetchJob billAutoFetchJob) {
        this.billRepository = billRepository;
        this.billFetchRepository = billFetchRepository;
        this.billPaymentRepository = billPaymentRepository;
        this.clientRepository = clientRepository;
        this.activityLogService = activityLogService;
        this.categoryLabels = categoryLabels;
        this.branchRepository = branchRepository;
        this.appUserRepository = appUserRepository;
        this.billAutoFetchJob = billAutoFetchJob;
    }

    public OrganisationManagedBillsController(
            BillRepository billRepository,
            BillFetchRepository billFetchRepository,
            BillPaymentRepository billPaymentRepository,
            ClientRepository clientRepository,
            BillActivityLogService activityLogService,
            CategoryLabels categoryLabels,
            BranchRepository branchRepository,
            AppUserRepository appUserRepository) {
        this(billRepository, billFetchRepository, billPaymentRepository, clientRepository,
                activityLogService, categoryLabels, branchRepository, appUserRepository, null);
    }

    /** Triggers one multi-instance-safe daily auto-fetch sweep (for Cloud Scheduler or Org Admin). */
    @PostMapping("/auto-fetch/run")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    public BillAutoFetchJob.RunSummary triggerAutoFetch() {
        return billAutoFetchJob.runNow();
    }

    /** Every client's managed bills, or just one client's if {@code clientId} is given. */
    @GetMapping
    public List<BillDtos.ManagedBillDto> list(@RequestParam(required = false) String clientId) {
        List<Bill> bills = clientId != null
                ? billRepository.findByClientIdOrderByCreatedAtDesc(clientId)
                : billRepository.findAllByOrderByBillIdDesc();
        return toManagedBillDtos(bills);
    }

    /** Every corporate bill whose latest fetch succeeded and is currently due/unpaid. */
    @GetMapping("/dues")
    public List<BillDtos.ManagedBillDto> listDues(@RequestParam(required = false) String clientId) {
        List<Bill> bills = billRepository.findDueBills(clientId);
        return toManagedBillDtos(bills);
    }

    private List<BillDtos.ManagedBillDto> toManagedBillDtos(List<Bill> bills) {
        if (bills.isEmpty()) {
            return List.of();
        }
        Function<String, String> serviceNames = categoryLabels.lookup();
        var clients = BillDtos.clientsById(clientRepository, bills.stream().map(Bill::getClientId).toList());
        Function<String, String> clientNames = BillDtos.clientNameLookup(clients);
        Function<String, String> clientCodes = BillDtos.clientCodeLookup(clients);
        Function<String, String> branches = branchNamesForBills(bills);
        var users = BillDtos.userLookup(appUserRepository, bills.stream().map(Bill::getUserId).toList());
        return bills.stream()
                .map(b -> BillDtos.ManagedBillDto.from(b, serviceNames, clientNames, clientCodes, branches, users))
                .toList();
    }

    @GetMapping("/{billId}")
    public BillDtos.ManagedBillDto get(@PathVariable String billId) {
        return toDto(getOrThrow(billId));
    }

    @GetMapping("/fetches/{fetchId}")
    public BillDtos.BillFetchDto getFetch(@PathVariable UUID fetchId) {
        BillFetch fetch = billFetchRepository.findById(fetchId)
                .orElseThrow(() -> new ResourceNotFoundException("Bill fetch not found"));
        return BillDtos.BillFetchDto.from(fetch);
    }

    @GetMapping("/{billId}/payments")
    public List<BillDtos.BillPaymentDto> payments(@PathVariable String billId) {
        Bill bill = getOrThrow(billId);
        Function<String, String> names = categoryLabels.lookup();
        Function<String, String> branchLookup = singleBranchLookup(bill.getBranchId());
        return billPaymentRepository.findByBillIdOrderByCreatedAtDesc(billId).stream()
                .map(p -> BillDtos.BillPaymentDto.from(p, bill, names, false, false, null, null, null, branchLookup))
                .toList();
    }

    @GetMapping("/{billId}/payments/{paymentId}")
    public BillDtos.BillPaymentDto payment(@PathVariable String billId, @PathVariable UUID paymentId) {
        Bill bill = getOrThrow(billId);
        BillPayment payment = getOwnedPayment(bill, paymentId);
        return BillDtos.BillPaymentDto.from(
                payment, bill, categoryLabels.lookup(), false, false, null, null, null, singleBranchLookup(bill.getBranchId()));
    }

    @GetMapping("/{billId}/payments/{paymentId}/activity-log")
    public List<BillDtos.ActivityLogDto> paymentActivityLog(@PathVariable String billId, @PathVariable UUID paymentId) {
        Bill bill = getOrThrow(billId);
        getOwnedPayment(bill, paymentId); // 404s if not this bill's
        return activityLogService.listForBillPayment(paymentId).stream().map(BillDtos.ActivityLogDto::from).toList();
    }

    private Bill getOrThrow(String billId) {
        return billRepository.findById(billId).orElseThrow(() -> new ResourceNotFoundException("Bill not found"));
    }

    private BillPayment getOwnedPayment(Bill bill, UUID paymentId) {
        BillPayment payment = billPaymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Bill payment not found"));
        if (!payment.getBillId().equals(bill.getId())) {
            throw new ResourceNotFoundException("Bill payment not found");
        }
        return payment;
    }

    private BillDtos.ManagedBillDto toDto(Bill bill) {
        var clients = BillDtos.clientsById(clientRepository, List.of(bill.getClientId()));
        return BillDtos.ManagedBillDto.from(
                bill,
                categoryLabels.lookup(),
                BillDtos.clientNameLookup(clients),
                BillDtos.clientCodeLookup(clients),
                singleBranchLookup(bill.getBranchId()),
                BillDtos.singleUserLookup(appUserRepository, bill.getUserId()));
    }

    private Function<String, String> branchNamesForBills(List<Bill> bills) {
        var branchIds = bills.stream()
                .map(Bill::getBranchId)
                .filter(id -> id != null && !id.isBlank())
                .collect(Collectors.toSet());
        if (branchIds.isEmpty()) {
            return id -> null;
        }
        var names = branchRepository.findAllById(branchIds).stream()
                .collect(Collectors.toMap(Branch::getId, Branch::getName, (left, right) -> left));
        return names::get;
    }

    private Function<String, String> singleBranchLookup(String branchId) {
        if (branchId == null || branchId.isBlank()) {
            return id -> null;
        }
        String name = branchRepository.findById(branchId).map(Branch::getName).orElse(null);
        return id -> branchId.equals(id) ? name : null;
    }
}
