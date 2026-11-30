package com.b2bfintech.app.controller;

import com.b2bfintech.app.service.CategoryLabels;
import com.b2bfintech.app.service.VendorSettlementService;
import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.repository.BillPaymentRepository;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.common.document.DocumentStorageService;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.common.security.AuthenticatedUser;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.MediaTypeFactory;
import org.springframework.web.bind.annotation.PathVariable;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/paytrix/settlements")
@PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','CHECKER')")
public class OrganisationSettlementController {

    private final VendorSettlementService settlementService;
    private final BillRepository billRepository;
    private final CategoryLabels categoryLabels;
    private final BillPaymentRepository billPaymentRepository;
    private final DocumentStorageService storageService;

    public OrganisationSettlementController(
            VendorSettlementService settlementService, BillRepository billRepository,
            CategoryLabels categoryLabels, BillPaymentRepository billPaymentRepository,
            DocumentStorageService storageService) {
        this.settlementService = settlementService;
        this.billRepository = billRepository;
        this.categoryLabels = categoryLabels;
        this.billPaymentRepository = billPaymentRepository;
        this.storageService = storageService;
    }

    @GetMapping("/verify")
    public List<BillDtos.BillPaymentDto> verifyQueue() {
        return toDtos(settlementService.awaitingVerification());
    }

    @PostMapping("/verify")
    public List<VendorSettlementService.VerifyOutcome> verify(
            @Valid @RequestBody VerifyRequest request, @AuthenticationPrincipal AuthenticatedUser principal) {
        List<VendorSettlementService.VerifyOutcome> results = new ArrayList<>();
        for (UUID id : request.billPaymentIds()) {
            try {
                results.add(settlementService.verifyOne(id, request.reason(), principal));
            } catch (RuntimeException ex) {
                results.add(new VendorSettlementService.VerifyOutcome(id, false, ex.getMessage()));
            }
        }
        return results;
    }

    @PostMapping("/verify-bbps")
    public List<VendorSettlementService.VerifyOutcome> verifyViaBbps(
            @Valid @RequestBody VerifyBbpsRequest request, @AuthenticationPrincipal AuthenticatedUser principal) {
        List<VendorSettlementService.VerifyOutcome> results = new ArrayList<>();
        for (UUID id : request.billPaymentIds()) {
            try {
                results.add(settlementService.verifyViaBbpsOne(id, principal));
            } catch (RuntimeException ex) {
                results.add(new VendorSettlementService.VerifyOutcome(id, false, ex.getMessage()));
            }
        }
        return results;
    }

    @PostMapping("/{billPaymentId}/bbps-check")
    public VendorSettlementService.BbpsCheck bbpsCheck(
            @PathVariable UUID billPaymentId, @AuthenticationPrincipal AuthenticatedUser principal) {
        return settlementService.bbpsCheck(billPaymentId, principal);
    }

    @GetMapping("/{billPaymentId}/proof")
    public ResponseEntity<InputStreamResource> proof(@PathVariable UUID billPaymentId) {
        BillPayment payment = billPaymentRepository.findById(billPaymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Bill payment not found"));
        String path = payment.getPaymentProof();
        if (path == null || path.isBlank()) {
            throw new ResourceNotFoundException("No proof of payment was attached");
        }
        String fileName = path.substring(path.lastIndexOf('/') + 1);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + fileName + "\"")
                .contentType(MediaTypeFactory.getMediaType(fileName).orElse(MediaType.APPLICATION_OCTET_STREAM))
                .body(new InputStreamResource(storageService.load(path)));
    }

    @GetMapping("/reimburse")
    public List<BillDtos.BillPaymentDto> reimburseQueue() {
        return toDtos(settlementService.awaitingReimbursement());
    }

    @PostMapping("/reimburse")
    public VendorSettlementService.PayoutResult reimburse(
            @Valid @RequestBody ReimburseRequest request, @AuthenticationPrincipal AuthenticatedUser principal) {
        return settlementService.reimburse(
                request.vendorClientId(), request.billPaymentIds(), request.reference(), request.mode(), principal);
    }

    @GetMapping("/paid")
    public List<VendorSettlementService.PaidPayment> paid(
            @RequestParam(required = false) String vendorClientId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd) {
        return settlementService.paid(vendorClientId, periodStart, periodEnd);
    }

    @GetMapping("/commission")
    public VendorSettlementService.CommissionPreview commission(
            @RequestParam String vendorClientId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd) {
        return settlementService.preview(vendorClientId, periodStart, periodEnd);
    }

    @GetMapping("/commission/export")
    public ResponseEntity<byte[]> exportCommission(
            @RequestParam String vendorClientId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd) throws IOException {
        byte[] xlsx = CommissionReportSheet.workbook(settlementService.preview(vendorClientId, periodStart, periodEnd));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"vendor-commission.xlsx\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(xlsx);
    }

    @PostMapping("/commission")
    public VendorSettlementService.CommissionResult closeCommission(
            @Valid @RequestBody CloseCycleRequest request, @AuthenticationPrincipal AuthenticatedUser principal) {
        return settlementService.close(
                request.vendorClientId(), request.periodStart(), request.periodEnd(),
                request.reference(), request.mode(), principal);
    }

    private List<BillDtos.BillPaymentDto> toDtos(List<BillPayment> payments) {
        if (payments.isEmpty()) {
            return List.of();
        }
        var names = categoryLabels.lookup();
        var billIds = payments.stream()
                .map(BillPayment::getBillId)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        var billsById = billIds.isEmpty()
                ? java.util.Map.<String, Bill>of()
                : billRepository.findAllById(billIds).stream()
                        .collect(java.util.stream.Collectors.toMap(
                                Bill::getId, java.util.function.Function.identity(), (left, right) -> left));
        return payments.stream()
                .map(payment -> {
                    Bill bill = billsById.get(payment.getBillId());
                    if (bill == null) {
                        throw new ResourceNotFoundException("Bill not found");
                    }
                    String vendorName = payment.isWithVendor() ? payment.getBillAssignedToName() : null;
                    return BillDtos.BillPaymentDto.from(payment, bill, names, false, false, id -> vendorName);
                })
                .toList();
    }

    public record VerifyRequest(
            @NotEmpty List<UUID> billPaymentIds,
            @NotBlank @Size(max = 500) String reason) {
    }

    public record VerifyBbpsRequest(@NotEmpty List<UUID> billPaymentIds) {
    }

    public record ReimburseRequest(
            @NotNull String vendorClientId,
            @NotEmpty List<UUID> billPaymentIds,
            @NotBlank @Size(max = 120) String reference,
            String mode) {
    }

    public record CloseCycleRequest(
            @NotNull String vendorClientId,
            @NotNull LocalDate periodStart,
            @NotNull LocalDate periodEnd,
            @NotBlank @Size(max = 120) String reference,
            String mode) {
    }

}
