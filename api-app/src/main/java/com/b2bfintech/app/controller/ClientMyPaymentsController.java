package com.b2bfintech.app.controller;

import com.b2bfintech.app.service.CashbackSummaryService;
import com.b2bfintech.app.service.BranchService;
import com.b2bfintech.app.service.CategoryLabels;
import com.b2bfintech.app.service.ClientPaymentService;
import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillFetch;
import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.repository.BillFetchRepository;
import com.b2bfintech.billing.repository.BillPaymentRepository;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.common.security.AuthenticatedUser;
import com.b2bfintech.common.security.ClientScopeGuard;
import com.b2bfintech.organisation.entity.Branch;
import com.b2bfintech.organisation.repository.BranchRepository;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The corporate's My Dues (unpaid fetches) and My Payments (bill_payment rows). */
@RestController
@RequestMapping("/api/v1/clients/{clientId}")
@PreAuthorize("hasAnyRole('CORP_ADMIN','CORP_OPERATOR','BRANCH_USER')")
public class ClientMyPaymentsController {

    private final ClientPaymentService clientPaymentService;
    private final BillPaymentRepository billPaymentRepository;
    private final BillFetchRepository billFetchRepository;
    private final BillRepository billRepository;
    private final CategoryLabels categoryLabels;
    private final BranchRepository branchRepository;
    private final CashbackSummaryService cashbackSummaryService;
    private final BranchService branchService;

    public ClientMyPaymentsController(
            ClientPaymentService clientPaymentService, BillPaymentRepository billPaymentRepository,
            BillFetchRepository billFetchRepository, BillRepository billRepository,
            CategoryLabels categoryLabels, BranchRepository branchRepository,
            CashbackSummaryService cashbackSummaryService, BranchService branchService) {
        this.clientPaymentService = clientPaymentService;
        this.billPaymentRepository = billPaymentRepository;
        this.billFetchRepository = billFetchRepository;
        this.billRepository = billRepository;
        this.categoryLabels = categoryLabels;
        this.branchRepository = branchRepository;
        this.cashbackSummaryService = cashbackSummaryService;
        this.branchService = branchService;
    }

    @GetMapping("/cashback-summary")
    @PreAuthorize("hasRole('CORP_ADMIN')")
    public CashbackSummaryService.Summary cashback(
            @PathVariable String clientId, @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCorporateAccess(principal, clientId);
        return cashbackSummaryService.forCorporate(clientId);
    }

    @GetMapping("/my-dues")
    public List<BillDtos.BillPaymentDto> dues(@PathVariable String clientId, @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCorporateAccess(principal, clientId);
        Function<String, String> names = categoryLabels.lookup();
        Function<String, String> branches = branchNames(clientId);
        boolean branchScoped = "BRANCH_USER".equals(principal.role());
        List<String> allowedBranches = branchScoped ? branchService.branchIdsFor(principal) : null;
        List<BillFetch> dues = branchScoped
                ? billFetchRepository.findDuesByBranches(clientId, allowedBranches)
                : billFetchRepository.findDues(clientId);
        if (dues.isEmpty()) {
            return List.of();
        }
        Set<String> billIds = dues.stream().map(BillFetch::getBillId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, Bill> bills = billIds.isEmpty()
                ? Map.of()
                : billRepository.findAllById(billIds).stream()
                        .collect(Collectors.toMap(Bill::getId, Function.identity(), (left, right) -> left));
        return dues.stream()
                .filter(fetch -> bills.containsKey(fetch.getBillId()))
                .map(fetch -> BillDtos.BillPaymentDto.fromDue(fetch, bills.get(fetch.getBillId()), names, branches))
                .toList();
    }

    @PostMapping("/my-dues/pay")
    @PreAuthorize("hasAnyRole('CORP_ADMIN','CORP_OPERATOR')")
    public List<BillDtos.CorpPaymentDto> pay(@PathVariable String clientId, @RequestBody PayRequest request,
                                             @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCorporateAccess(principal, clientId);
        if ("BRANCH_USER".equals(principal.role())) {
            throw new BadRequestException("A branch cannot pay bills");
        }
        Function<String, String> branches = branchNames(clientId);
        List<BillPayment> paid = clientPaymentService.payDues(clientId, request.billFetchIds(), principal.userId());
        Map<String, Bill> bills = loadBills(paid);
        return paid.stream()
                .map(payment -> toDto(payment, bills, branches))
                .toList();
    }

    @GetMapping("/my-payments")
    public List<BillDtos.CorpPaymentDto> payments(@PathVariable String clientId, @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCorporateAccess(principal, clientId);
        Function<String, String> branches = branchNames(clientId);
        List<BillPayment> rows = billPaymentRepository.findByClientIdOrderByCreatedAtDesc(clientId);
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<String, Bill> bills = loadBills(rows);
        Set<String> allowedBranches = "BRANCH_USER".equals(principal.role())
                ? new HashSet<>(branchService.branchIdsFor(principal))
                : null;
        return rows.stream()
                .filter(payment -> {
                    Bill bill = bills.get(payment.getBillId());
                    if (bill == null) {
                        throw new ResourceNotFoundException("Bill not found");
                    }
                    return allowedBranches == null
                            || (bill.getBranchId() != null && allowedBranches.contains(bill.getBranchId()));
                })
                .map(payment -> toDto(payment, bills, branches))
                .toList();
    }

    private Map<String, Bill> loadBills(List<BillPayment> payments) {
        Set<String> ids = payments.stream().map(BillPayment::getBillId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Map.of();
        }
        return billRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Bill::getId, Function.identity(), (left, right) -> left));
    }

    private BillDtos.CorpPaymentDto toDto(BillPayment payment, Map<String, Bill> bills, Function<String, String> branches) {
        Bill bill = bills.get(payment.getBillId());
        if (bill == null) {
            throw new ResourceNotFoundException("Bill not found");
        }
        return BillDtos.CorpPaymentDto.from(payment, bill, branches);
    }

    private Function<String, String> branchNames(String clientId) {
        Map<String, String> names = branchRepository.findBySourceIdOrderByNameAsc(clientId).stream()
                .collect(Collectors.toMap(Branch::getId, Branch::getName, (left, right) -> left));
        return names::get;
    }

    public record PayRequest(@NotEmpty List<UUID> billFetchIds) {
    }
}
