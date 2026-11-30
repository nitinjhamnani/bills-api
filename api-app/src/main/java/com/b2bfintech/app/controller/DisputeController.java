package com.b2bfintech.app.controller;

import com.b2bfintech.app.service.DisputeService;
import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillDispute;
import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.repository.BillPaymentRepository;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.common.security.AuthenticatedUser;
import com.b2bfintech.common.security.ClientScopeGuard;
import com.b2bfintech.organisation.repository.ClientRepository;
import com.b2bfintech.app.service.CategoryLabels;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/** Customer-disputed bill payments: clients raise them, organisation admins/checkers resolve them (implementation plan &sect;8). */
@RestController
public class DisputeController {

    private final DisputeService disputeService;
    private final BillPaymentRepository billPaymentRepository;
    private final BillRepository billRepository;
    private final ClientRepository clientRepository;
    private final CategoryLabels categoryLabels;

    public DisputeController(DisputeService disputeService, BillPaymentRepository billPaymentRepository,
                              BillRepository billRepository, ClientRepository clientRepository,
                              CategoryLabels categoryLabels) {
        this.disputeService = disputeService;
        this.billPaymentRepository = billPaymentRepository;
        this.billRepository = billRepository;
        this.clientRepository = clientRepository;
        this.categoryLabels = categoryLabels;
    }

    @PostMapping("/api/v1/bill-payments/{billPaymentId}/disputes")
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','CORP_ADMIN','CORP_OPERATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    public DisputeDto raise(@PathVariable UUID billPaymentId, @RequestBody RaiseRequest request,
                             @AuthenticationPrincipal AuthenticatedUser principal) {
        if (principal.isClientUser()) {
            BillPayment payment = billPaymentRepository.findById(billPaymentId)
                    .orElseThrow(() -> new ResourceNotFoundException("Bill payment not found"));
            ClientScopeGuard.assertCorporateAccess(principal, payment.getClientId());
        }
        return toDto(disputeService.raise(billPaymentId, request.reason(), principal.phoneNumber(), principal.clientId()));
    }

    @GetMapping("/api/v1/bill-payments/{billPaymentId}/disputes")
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','MAKER','CHECKER','VIEWER','CORP_ADMIN','CORP_OPERATOR')")
    public List<DisputeDto> listForBillPayment(@PathVariable UUID billPaymentId,
                                               @AuthenticationPrincipal AuthenticatedUser principal) {
        BillPayment payment = billPaymentRepository.findById(billPaymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Bill payment not found"));
        ClientScopeGuard.assertCorporateAccess(principal, payment.getClientId());
        return toDtos(disputeService.listForBillPayment(billPaymentId));
    }

    @GetMapping("/api/v1/paytrix/disputes")
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','CHECKER','MAKER','VIEWER')")
    public List<DisputeDto> listAll() {
        return toDtos(disputeService.listAll());
    }

    @PostMapping("/api/v1/paytrix/disputes/{id}/resolve")
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','CHECKER')")
    public DisputeDto resolve(@PathVariable UUID id, @RequestBody ResolveRequest request,
                               @AuthenticationPrincipal AuthenticatedUser principal) {
        return toDto(disputeService.resolve(id, request.valid(), request.notes(), principal.phoneNumber(), principal.userId()));
    }

    private List<DisputeDto> toDtos(List<BillDispute> disputes) {
        if (disputes.isEmpty()) {
            return List.of();
        }
        Function<String, String> names = categoryLabels.lookup();
        java.util.Set<UUID> paymentIds = disputes.stream()
                .map(BillDispute::getBillPaymentId)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        java.util.Map<UUID, BillPayment> paymentsById = paymentIds.isEmpty()
                ? java.util.Map.of()
                : billPaymentRepository.findAllById(paymentIds).stream()
                        .collect(java.util.stream.Collectors.toMap(
                                BillPayment::getId, Function.identity(), (left, right) -> left));
        java.util.Set<String> billIds = paymentsById.values().stream()
                .map(BillPayment::getBillId)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        java.util.Map<String, Bill> billsById = billIds.isEmpty()
                ? java.util.Map.of()
                : billRepository.findAllById(billIds).stream()
                        .collect(java.util.stream.Collectors.toMap(
                                Bill::getId, Function.identity(), (left, right) -> left));
        var clientsById = BillDtos.clientsById(
                clientRepository,
                paymentsById.values().stream().map(BillPayment::getClientId).toList());
        return disputes.stream()
                .map(d -> {
                    BillPayment payment = paymentsById.get(d.getBillPaymentId());
                    BillDtos.BillPaymentDto billPaymentDto = null;
                    String clientId = null;
                    String clientName = null;
                    String clientCode = null;
                    if (payment != null) {
                        Bill bill = billsById.get(payment.getBillId());
                        if (bill != null) {
                            billPaymentDto = BillDtos.BillPaymentDto.from(payment, bill, names);
                        }
                        clientId = payment.getClientId();
                        var client = clientsById.get(clientId);
                        clientName = client != null ? client.getClientName() : "Unknown client";
                        clientCode = client != null ? client.getClientCode() : null;
                    }
                    return new DisputeDto(
                            d.getId().toString(), d.getBillPaymentId().toString(), d.getReason(),
                            d.getStatus().name(), d.getResolutionNotes(), d.getRaisedBy(), d.getResolvedBy(),
                            d.getCreatedAt(), clientId, clientName, clientCode, billPaymentDto);
                })
                .toList();
    }

    private DisputeDto toDto(BillDispute d) {
        return toDtos(List.of(d)).get(0);
    }

    public record RaiseRequest(@NotBlank String reason) {
    }

    public record ResolveRequest(boolean valid, String notes) {
    }

    public record DisputeDto(String id, String billPaymentId, String reason, String status, String resolutionNotes,
                              String raisedBy, String resolvedBy, Instant createdAt,
                              String clientId, String clientName, String clientCode, BillDtos.BillPaymentDto billPayment) {
    }
}
