package com.b2bfintech.app.controller;

import com.b2bfintech.app.service.CategoryLabels;
import com.b2bfintech.app.service.ClientAccountGuard;
import com.b2bfintech.app.service.VendorPaymentService;
import com.b2bfintech.app.service.VendorSettlementService;
import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.entity.VendorPayment;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.billing.repository.VendorPaymentRepository;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.common.security.AuthenticatedUser;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.service.ClientService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/client")
@PreAuthorize("hasAnyRole('VENDOR_ADMIN','VENDOR_OPERATOR')")
public class VendorCommissionController {

    private final VendorPaymentService vendorPaymentService;
    private final VendorSettlementService vendorSettlementService;
    private final ClientAccountGuard clientAccountGuard;
    private final ClientService clientService;
    private final BillRepository billRepository;
    private final CategoryLabels categoryLabels;
    private final VendorPaymentRepository vendorPaymentRepository;

    public VendorCommissionController(
            VendorPaymentService vendorPaymentService, VendorSettlementService vendorSettlementService,
            ClientAccountGuard clientAccountGuard, ClientService clientService,
            BillRepository billRepository, CategoryLabels categoryLabels,
            VendorPaymentRepository vendorPaymentRepository) {
        this.vendorPaymentService = vendorPaymentService;
        this.vendorSettlementService = vendorSettlementService;
        this.clientAccountGuard = clientAccountGuard;
        this.clientService = clientService;
        this.billRepository = billRepository;
        this.categoryLabels = categoryLabels;
        this.vendorPaymentRepository = vendorPaymentRepository;
    }

    @GetMapping("/transactions")
    public List<VendorSettlementService.VendorTransactionRow> transactions(
            @AuthenticationPrincipal AuthenticatedUser principal) {
        return vendorSettlementService.transactions(vendor(principal).getId());
    }

    @GetMapping("/assigned-bills")
    public List<BillDtos.BillPaymentDto> assigned(@AuthenticationPrincipal AuthenticatedUser principal) {
        Client vendor = vendor(principal);
        return toDtos(vendorPaymentService.assigned(vendor.getId()), p -> vendor.getClientName());
    }

    @PostMapping("/assigned-bills/{id}/in-progress")
    @PreAuthorize("hasRole('VENDOR_ADMIN')")
    public BillDtos.BillPaymentDto markInProgress(
            @PathVariable UUID id, @AuthenticationPrincipal AuthenticatedUser principal) {
        Client vendor = clientAccountGuard.requireActiveVendor(vendor(principal).getId());
        BillPayment payment = vendorPaymentService.markInProgress(vendor.getId(), id, principal.phoneNumber());
        return toDto(payment, vendor.getClientName());
    }

    @GetMapping("/assigned-bills/export")
    @PreAuthorize("hasRole('VENDOR_ADMIN')")
    public ResponseEntity<byte[]> exportAssigned(
            @RequestParam List<UUID> ids, @AuthenticationPrincipal AuthenticatedUser principal) throws IOException {
        Client vendor = clientAccountGuard.requireActiveVendor(vendor(principal).getId());
        List<BillDtos.BillPaymentDto> rows = toDtos(
                vendorPaymentService.sheetBills(vendor.getId(), ids),
                p -> vendor.getClientName());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"assigned-bills.xlsx\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(VendorBillSheet.workbook(rows));
    }

    @PostMapping(value = "/assigned-bills/import/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('VENDOR_ADMIN')")
    public SheetPreview previewImport(
            @RequestParam MultipartFile file, @RequestParam List<UUID> ids,
            @AuthenticationPrincipal AuthenticatedUser principal) throws IOException {
        Client vendor = clientAccountGuard.requireActiveVendor(vendor(principal).getId());
        Set<UUID> selected = selected(vendor.getId(), ids);
        int inProgress = 0;
        int paid = 0;
        int unchanged = 0;
        List<SheetRowNote> errors = new ArrayList<>();
        for (VendorBillSheet.RawRow row : VendorBillSheet.read(file.getInputStream())) {
            VendorPaymentService.SheetDecision decision = vendorPaymentService.decide(
                    vendor.getId(), row.paymentId(), row.status(),
                    row.bbpsTransactionId(), row.externalTransactionId(), selected);
            if (decision.error() != null) {
                errors.add(new SheetRowNote(row.row(), decision.error()));
            } else if ("IN_PROGRESS".equals(decision.action())) {
                inProgress++;
            } else if ("PAID".equals(decision.action())) {
                paid++;
            } else {
                unchanged++;
            }
        }
        return new SheetPreview(inProgress, paid, unchanged, errors);
    }

    @PostMapping(value = "/assigned-bills/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('VENDOR_ADMIN')")
    public List<BillDtos.BulkRowResult> importAssigned(
            @RequestParam MultipartFile file, @RequestParam List<UUID> ids,
            @AuthenticationPrincipal AuthenticatedUser principal) throws IOException {
        Client vendor = clientAccountGuard.requireActiveVendor(vendor(principal).getId());
        Set<UUID> selected = selected(vendor.getId(), ids);
        List<BillDtos.BulkRowResult> results = new ArrayList<>();
        for (VendorBillSheet.RawRow row : VendorBillSheet.read(file.getInputStream())) {
            VendorPaymentService.SheetDecision decision = vendorPaymentService.decide(
                    vendor.getId(), row.paymentId(), row.status(),
                    row.bbpsTransactionId(), row.externalTransactionId(), selected);
            if (decision.error() != null) {
                results.add(new BillDtos.BulkRowResult(row.row(), false, row.paymentId(), decision.error()));
                continue;
            }
            if (decision.action() == null) {
                continue;
            }
            try {
                if ("PAID".equals(decision.action())) {
                    vendorPaymentService.markPaid(
                            vendor.getId(), UUID.fromString(row.paymentId().trim()),
                            row.externalTransactionId(), row.bbpsTransactionId(), null, principal.phoneNumber());
                } else {
                    vendorPaymentService.markInProgress(
                            vendor.getId(), UUID.fromString(row.paymentId().trim()), principal.phoneNumber());
                }
                results.add(new BillDtos.BulkRowResult(row.row(), true, row.paymentId(), null));
            } catch (RuntimeException ex) {
                results.add(new BillDtos.BulkRowResult(row.row(), false, row.paymentId(), ex.getMessage()));
            }
        }
        return results;
    }

    @PostMapping(value = "/assigned-bills/{id}/mark-paid", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('VENDOR_ADMIN')")
    public BillDtos.BillPaymentDto markPaid(
            @PathVariable UUID id,
            @RequestParam(required = false) String transactionReference,
            @RequestParam(required = false) String bbpsReference,
            @RequestParam(required = false) MultipartFile proof,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        Client vendor = clientAccountGuard.requireActiveVendor(vendor(principal).getId());
        BillPayment payment = vendorPaymentService.markPaid(
                vendor.getId(), id, transactionReference, bbpsReference, proof, principal.phoneNumber());
        return toDto(payment, vendor.getClientName());
    }

    @PostMapping("/assigned-bills/reject")
    @PreAuthorize("hasRole('VENDOR_ADMIN')")
    public List<BillDtos.BillPaymentDto> rejectMany(
            @Valid @RequestBody RejectManyRequest request, @AuthenticationPrincipal AuthenticatedUser principal) {
        Client vendor = clientAccountGuard.requireActiveVendor(vendor(principal).getId());
        List<BillPayment> rejected = vendorPaymentService
                .rejectMany(vendor.getId(), request.billPaymentIds(), request.reason(), principal.phoneNumber());
        return toDtos(rejected, BillPayment::getBillAssignedToName);
    }

    @PostMapping("/assigned-bills/{id}/reject")
    @PreAuthorize("hasRole('VENDOR_ADMIN')")
    public BillDtos.BillPaymentDto reject(
            @PathVariable UUID id, @Valid @RequestBody RejectRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        Client vendor = clientAccountGuard.requireActiveVendor(vendor(principal).getId());
        BillPayment payment = vendorPaymentService.reject(vendor.getId(), id, request.reason(), principal.phoneNumber());
        return toDto(payment, assignedName(payment));
    }

    private List<BillDtos.BillPaymentDto> toDtos(
            List<BillPayment> payments, java.util.function.Function<BillPayment, String> vendorNameFn) {
        if (payments.isEmpty()) {
            return List.of();
        }
        var names = categoryLabels.lookup();
        var billIds = payments.stream()
                .map(BillPayment::getBillId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        var billsById = billIds.isEmpty()
                ? java.util.Map.<String, Bill>of()
                : billRepository.findAllById(billIds).stream()
                        .collect(Collectors.toMap(Bill::getId, java.util.function.Function.identity(), (left, right) -> left));
        var owedByPaymentId = vendorPaymentRepository.findByBillPaymentIdIn(
                        payments.stream().map(BillPayment::getId).toList())
                .stream()
                .collect(Collectors.toMap(
                        VendorPayment::getBillPaymentId, java.util.function.Function.identity(), (left, right) -> left));
        return payments.stream()
                .map(payment -> {
                    Bill bill = billsById.get(payment.getBillId());
                    if (bill == null) {
                        throw new ResourceNotFoundException("Bill not found");
                    }
                    String vName = payment.isWithVendor() ? vendorNameFn.apply(payment) : null;
                    BillDtos.BillPaymentDto dto = BillDtos.BillPaymentDto.from(
                            payment, bill, names, false, false, id -> vName, null, null);
                    VendorPayment owed = owedByPaymentId.get(payment.getId());
                    if (owed != null && owed.getPaymentStatus() == VendorPayment.PaymentStatus.PAID) {
                        return dto.withReimbursedAt(owed.getPaymentMadeOn());
                    }
                    return dto;
                })
                .toList();
    }

    private BillDtos.BillPaymentDto toDto(BillPayment payment, String vendorName) {
        return toDtos(List.of(payment), p -> vendorName).get(0);
    }

    private Set<UUID> selected(String vendorClientId, List<UUID> ids) {
        return vendorPaymentService.sheetBills(vendorClientId, ids).stream()
                .map(BillPayment::getId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Client vendor(AuthenticatedUser principal) {
        if (principal == null || principal.clientId() == null || principal.clientId().isBlank()) {
            throw new BadRequestException("This action is only available to a vendor");
        }
        com.b2bfintech.common.security.ClientScopeGuard.assertVendorAccess(principal, principal.clientId());
        Client client = clientService.getById(principal.clientId());
        if (client.getClientType() != Client.ClientType.VENDOR) {
            throw new BadRequestException("Only a vendor can do this");
        }
        return client;
    }

    public record RejectRequest(@NotBlank @Size(max = 300) String reason) {
    }

    public record RejectManyRequest(
            @NotEmpty List<UUID> billPaymentIds,
            @NotBlank @Size(max = 300) String reason) {
    }

    public record SheetPreview(int inProgress, int paid, int unchanged, List<SheetRowNote> errors) {
    }

    public record SheetRowNote(int row, String message) {
    }

    private String assignedName(BillPayment payment) {
        if (payment.getAssignedVendorClientId() == null) {
            return null;
        }
        return clientService.getById(payment.getAssignedVendorClientId()).getClientName();
    }
}
