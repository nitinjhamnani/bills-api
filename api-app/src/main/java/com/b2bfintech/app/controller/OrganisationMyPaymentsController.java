package com.b2bfintech.app.controller;

import com.b2bfintech.app.service.CommissionAssignmentService;
import com.b2bfintech.app.service.MakerCheckerPolicy;
import com.b2bfintech.app.service.OrganisationPaymentService;
import com.b2bfintech.organisation.entity.Branch;
import com.b2bfintech.organisation.repository.BranchRepository;
import com.b2bfintech.organisation.service.ClientService;
import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.entity.VendorPayment;
import com.b2bfintech.billing.repository.BillPaymentRepository;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.billing.repository.VendorPaymentRepository;
import com.b2bfintech.common.exception.ApiException;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.common.security.AuthenticatedUser;
import com.b2bfintech.app.service.CategoryLabels;
import jakarta.validation.constraints.NotBlank;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DataValidation;
import org.apache.poi.ss.usermodel.DataValidationConstraint;
import org.apache.poi.ss.usermodel.DataValidationHelper;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The organisation's My Payments screen: every bill payment a client has made, including bills
 * assigned to a vendor, with pick-up, commission assignment, settlement, and a bulk Excel download/upload.
 */
@RestController
@RequestMapping("/api/v1/paytrix/my-payments")
@PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','MAKER','CHECKER','VIEWER')")
public class OrganisationMyPaymentsController {

    private final OrganisationPaymentService organisationPaymentService;
    private final BillPaymentRepository billPaymentRepository;
    private final BillRepository billRepository;
    private final CategoryLabels categoryLabels;
    private final MakerCheckerPolicy makerCheckerPolicy;
    private final ClientService clientService;
    private final CommissionAssignmentService commissionAssignmentService;
    private final BranchRepository branchRepository;
    private final VendorPaymentRepository vendorPaymentRepository;

    public OrganisationMyPaymentsController(
            OrganisationPaymentService organisationPaymentService, BillPaymentRepository billPaymentRepository,
            BillRepository billRepository, CategoryLabels categoryLabels,
            MakerCheckerPolicy makerCheckerPolicy,
            ClientService clientService, CommissionAssignmentService commissionAssignmentService,
            BranchRepository branchRepository, VendorPaymentRepository vendorPaymentRepository) {
        this.organisationPaymentService = organisationPaymentService;
        this.billPaymentRepository = billPaymentRepository;
        this.billRepository = billRepository;
        this.categoryLabels = categoryLabels;
        this.makerCheckerPolicy = makerCheckerPolicy;
        this.clientService = clientService;
        this.commissionAssignmentService = commissionAssignmentService;
        this.branchRepository = branchRepository;
        this.vendorPaymentRepository = vendorPaymentRepository;
    }

    @GetMapping
    public List<BillPaymentTableDto> list(@AuthenticationPrincipal AuthenticatedUser principal) {
        var rows = billPaymentRepository.findAllTableRowsNewestFirst();
        var ctx = makerCheckerPolicy.prepareBatchContext(rows);
        return rows.stream()
                .map(row -> BillPaymentTableDto.from(
                        row,
                        ctx.awaitingChecker(row),
                        ctx.canSettleBill(principal, row)))
                .toList();
    }

    @GetMapping("/{id}")
    public BillDtos.BillPaymentDto get(@PathVariable java.util.UUID id, @AuthenticationPrincipal AuthenticatedUser principal) {
        return toDto(getOrThrow(id), categoryLabels.lookup(), principal);
    }

    /** Shows which selected bills a live commission would give to which vendor. Nothing is assigned. */
    @PostMapping("/assign-preview")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    public List<CommissionAssignmentService.AssignmentPlan> previewAssignment(@RequestBody AssignBillsRequest request) {
        return commissionAssignmentService.preview(billPaymentIds(request));
    }

    /** Assigns the selected bills to a specific vendor (when vendorId is provided) or via live commission rules. */
    @PostMapping("/assign")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    public List<CommissionAssignmentService.AssignmentPlan> assign(
            @RequestBody AssignBillsRequest request, @AuthenticationPrincipal AuthenticatedUser principal) {
        if (request != null && request.vendorId() != null && !request.vendorId().isBlank()) {
            return commissionAssignmentService.assignToVendor(
                    billPaymentIds(request), request.vendorId().trim(), principal.userId());
        }
        return commissionAssignmentService.assign(billPaymentIds(request), principal.userId());
    }

    @PostMapping("/{id}/pick-up")
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','MAKER')")
    public BillDtos.BillPaymentDto pickUp(@PathVariable java.util.UUID id, @AuthenticationPrincipal AuthenticatedUser principal) {
        return toDto(organisationPaymentService.pickUp(id, principal.phoneNumber()),
                categoryLabels.lookup(), principal);
    }

    @PostMapping("/{id}/mark-paid")
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','MAKER','CHECKER')")
    public BillDtos.BillPaymentDto markPaid(@PathVariable java.util.UUID id, @RequestBody MarkPaidRequest request,
                                             @AuthenticationPrincipal AuthenticatedUser principal) {
        return toDto(organisationPaymentService.markPaid(
                        id, principal, request.bbpsTransactionId(), request.externalTransactionId(), request.billType()),
                categoryLabels.lookup(), principal);
    }

    /** The BranchX wallet Direct Pay would debit. The browser does not call 10X itself. */
    @GetMapping("/bbps-balance")
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','MAKER','CHECKER')")
    public com.b2bfintech.common.spi.BillingProvider.WalletBalance bbpsBalance() {
        return organisationPaymentService.branchxWallet();
    }

    /** Pays this Paytrix-held bill through the biller. Vendor bills are refused. */
    @PostMapping("/{id}/pay-bbps")
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','MAKER','CHECKER')")
    public BillDtos.BillPaymentDto payBbps(@PathVariable java.util.UUID id, @AuthenticationPrincipal AuthenticatedUser principal) {
        return toDto(organisationPaymentService.payWithBbps(id, principal), categoryLabels.lookup(), principal);
    }

    @PostMapping("/{id}/mark-failed")
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','MAKER','CHECKER')")
    public BillDtos.BillPaymentDto markFailed(@PathVariable java.util.UUID id, @RequestBody MarkFailedRequest request,
                                               @AuthenticationPrincipal AuthenticatedUser principal) {
        return toDto(organisationPaymentService.markFailed(id, principal.phoneNumber(), request.reason()),
                categoryLabels.lookup(), principal);
    }

    /** Downloads the selected bill payments as an editable .xlsx. Status defaults to Paid so a
     * re-upload settles every row; change a row to Failed or Unchanged if needed. */
    @GetMapping("/export")
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','MAKER','CHECKER')")
    public ResponseEntity<byte[]> exportExcel(@RequestParam List<java.util.UUID> ids,
                                               @AuthenticationPrincipal AuthenticatedUser principal) throws IOException {
        Function<String, String> names = categoryLabels.lookup();
        java.util.LinkedHashSet<UUID> uniqueIds = new java.util.LinkedHashSet<>(ids);
        java.util.Map<UUID, BillPayment> byId = billPaymentRepository.findAllById(uniqueIds).stream()
                .collect(Collectors.toMap(BillPayment::getId, Function.identity(), (left, right) -> left));
        List<BillPayment> payments = new ArrayList<>(ids.size());
        for (UUID id : ids) {
            BillPayment p = byId.get(id);
            if (p == null) {
                throw new ResourceNotFoundException("Bill payment not found");
            }
            payments.add(p);
        }
        if (payments.stream().anyMatch(payment -> payment.getAssignedVendorClientId() != null)) {
            throw new com.b2bfintech.common.exception.BadRequestException(
                    "Only bills Paytrix is paying can be exported. Verify a vendor payment on this page instead.");
        }
        java.util.Set<String> billIds = payments.stream()
                .map(BillPayment::getBillId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        java.util.Map<String, Bill> billsById = billIds.isEmpty()
                ? java.util.Map.of()
                : billRepository.findAllById(billIds).stream()
                        .collect(Collectors.toMap(Bill::getId, Function.identity(), (left, right) -> left));
        java.util.Set<String> branchIds = billsById.values().stream()
                .map(Bill::getBranchId)
                .filter(bid -> bid != null && !bid.isBlank())
                .collect(Collectors.toSet());
        Function<String, String> branchLookup = branchIds.isEmpty()
                ? bid -> null
                : branchRepository.findAllById(branchIds).stream()
                        .collect(Collectors.toMap(Branch::getId, Branch::getName, (left, right) -> left))::get;
        List<BillDtos.BillPaymentDto> rows = payments.stream()
                .map(p -> {
                    Bill bill = billsById.get(p.getBillId());
                    if (bill == null) {
                        throw new ResourceNotFoundException("Bill not found");
                    }
                    return BillDtos.BillPaymentDto.from(
                            p, bill, names,
                            makerCheckerPolicy.awaitingChecker(p),
                            makerCheckerPolicy.canSettleBill(principal, p),
                            null, null, null, branchLookup);
                })
                .toList();
        byte[] xlsx = buildExportWorkbook(rows);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"bill-payments.xlsx\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(xlsx);
    }

    private static final String[] EXPORT_HEADERS = {
            "Bill Payment ID", "Client Consumer Number", "Biller", "Amount", "Due Date", "Current Status",
            "Status (change to Paid or Failed)", "BBPS Transaction ID", "External Transaction ID", "Bill Type", "Failure Reason",
    };
    private static final int STATUS_COL = 6;

    private static byte[] buildExportWorkbook(List<BillDtos.BillPaymentDto> rows) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Bill Payments");
            Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            CellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFont(headerFont);
            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < EXPORT_HEADERS.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(EXPORT_HEADERS[i]);
                cell.setCellStyle(headerStyle);
                sheet.setColumnWidth(i, 24 * 256);
            }

            Sheet listSheet = workbook.createSheet("Lists");
            listSheet.createRow(0).createCell(0).setCellValue("Unchanged");
            listSheet.createRow(1).createCell(0).setCellValue("Paid");
            listSheet.createRow(2).createCell(0).setCellValue("Failed");
            workbook.setSheetHidden(workbook.getSheetIndex(listSheet), true);
            var statusRange = workbook.createName();
            statusRange.setNameName("StatusList");
            statusRange.setRefersToFormula("Lists!$A$1:$A$3");

            DataValidationHelper dvHelper = sheet.getDataValidationHelper();
            DataValidationConstraint statusConstraint = dvHelper.createFormulaListConstraint("StatusList");
            DataValidation statusValidation = dvHelper.createValidation(
                    statusConstraint, new CellRangeAddressList(1, Math.max(rows.size(), 500), STATUS_COL, STATUS_COL));
            statusValidation.setShowErrorBox(true);
            sheet.addValidationData(statusValidation);

            int r = 1;
            for (BillDtos.BillPaymentDto p : rows) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(p.id());
                row.createCell(1).setCellValue(p.customerBillAccountNumber());
                row.createCell(2).setCellValue(p.billerName());
                row.createCell(3).setCellValue(p.amount().doubleValue());
                row.createCell(4).setCellValue(p.dueDate() == null ? "" : p.dueDate());
                row.createCell(5).setCellValue(p.orgStatus());
                row.createCell(6).setCellValue("Paid");
                row.createCell(7).setCellValue(p.bbpsTransactionId() == null ? "" : p.bbpsTransactionId());
                row.createCell(8).setCellValue(p.externalTransactionId() == null ? "" : p.externalTransactionId());
                row.createCell(9).setCellValue(p.billType() == null ? "" : p.billType());
                row.createCell(10).setCellValue(p.billPayFailureReason() == null ? "" : p.billPayFailureReason());
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            return out.toByteArray();
        }
    }

    /** Settles every row marked Paid (pick-up first if still awaiting pick-up). Failed rows
     * return to the queue. Unchanged/blank rows with no settlement fields are skipped. */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('ORGANISATION_ADMIN','MAKER','CHECKER')")
    public List<BillDtos.BulkRowResult> importExcel(@RequestParam MultipartFile file, @AuthenticationPrincipal AuthenticatedUser principal) {
        List<BillDtos.BulkRowResult> results = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
            Sheet sheet = workbook.getSheetAt(0);
            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                int rowNum = r + 1;
                Row row = sheet.getRow(r);
                if (row == null) continue;
                String idRaw = formatter.formatCellValue(row.getCell(0)).trim();
                if (idRaw.isEmpty()) continue;
                String status = formatter.formatCellValue(row.getCell(STATUS_COL)).trim();
                String bbps = formatter.formatCellValue(row.getCell(7)).trim();
                String external = formatter.formatCellValue(row.getCell(8)).trim();
                String billType = formatter.formatCellValue(row.getCell(9)).trim();
                String reason = formatter.formatCellValue(row.getCell(10)).trim();
                try {
                    java.util.UUID id = java.util.UUID.fromString(idRaw);
                    String normalized = status.replace(' ', '_').toUpperCase();
                    boolean markPaid = "PAID".equals(normalized) || "SUCCESS".equals(normalized)
                            || ((normalized.isEmpty() || "UNCHANGED".equals(normalized))
                            && (!bbps.isEmpty() || !billType.isEmpty()));
                    boolean markFailed = "FAILED".equals(normalized) || "FAIL".equals(normalized);
                    if (markPaid) {
                        organisationPaymentService.settleFromImport(
                                id, principal, true,
                                bbps.isEmpty() ? null : bbps, external.isEmpty() ? null : external, billType.isEmpty() ? null : billType, null);
                        results.add(new BillDtos.BulkRowResult(rowNum, true, idRaw, null));
                    } else if (markFailed) {
                        organisationPaymentService.settleFromImport(
                                id, principal, false, null, null, null, reason.isEmpty() ? null : reason);
                        results.add(new BillDtos.BulkRowResult(rowNum, true, idRaw, null));
                    }
                    // "Unchanged" or blank with no settlement fields - skipped, not an error.
                } catch (RuntimeException ex) {
                    results.add(new BillDtos.BulkRowResult(rowNum, false, idRaw, ex.getMessage()));
                }
            }
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_REQUEST",
                    "Could not read the uploaded file - make sure it's a valid, unprotected .xlsx (re-saving with some spreadsheet apps, e.g. Numbers, can subtly change the file format). "
                            + describeCause(ex));
        }
        return results;
    }

    private static String describeCause(Exception ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? "" : "Detail: " + message;
    }

    private static List<java.util.UUID> billPaymentIds(AssignBillsRequest request) {
        if (request == null || request.billPaymentIds() == null || request.billPaymentIds().isEmpty()) {
            throw new BadRequestException("Choose at least one bill");
        }
        return request.billPaymentIds();
    }

    private BillPayment getOrThrow(java.util.UUID id) {
        return billPaymentRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Bill payment not found"));
    }

    private BillDtos.BillPaymentDto toDto(BillPayment payment, Function<String, String> names, AuthenticatedUser principal) {
        Bill bill = billRepository.findById(payment.getBillId()).orElseThrow(() -> new ResourceNotFoundException("Bill not found"));
        BigDecimal percent = null;
        BigDecimal commissionAmount = null;
        if (payment.isWithVendor()) {
            VendorPayment owed = vendorPaymentRepository.findByBillPaymentId(payment.getId()).orElse(null);
            if (owed != null && owed.getCommissionPercent() != null) {
                percent = owed.getCommissionPercent();
                commissionAmount = owed.commissionAmount();
            } else {
                percent = commissionAssignmentService.currentPercent(payment, bill).orElse(null);
                if (percent != null && payment.getBillAmount() != null) {
                    commissionAmount = payment.getBillAmount()
                            .multiply(percent)
                            .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
                }
            }
        }
        String branchId = bill.getBranchId();
        String branchName = (branchId == null || branchId.isBlank())
                ? null
                : branchRepository.findById(branchId).map(Branch::getName).orElse(null);
        return BillDtos.BillPaymentDto.from(
                payment, bill, names,
                makerCheckerPolicy.awaitingChecker(payment),
                makerCheckerPolicy.canSettleBill(principal, payment),
                id -> clientService.find(id).map(client -> client.getClientName()).orElse(null),
                percent, commissionAmount,
                id -> branchId != null && branchId.equals(id) ? branchName : null);
    }

    public record AssignBillsRequest(List<java.util.UUID> billPaymentIds, String vendorId) {
    }

    public record MarkPaidRequest(String bbpsTransactionId, String externalTransactionId, String billType) {
    }

    public record MarkFailedRequest(@NotBlank String reason) {
    }

    /** Pure {@code bill_payment} row with zero joins to bills, corporates, branches, or commissions. */
    public record BillPaymentTableDto(
            String id,
            String billFetchId,
            String billId,
            String operatorName,
            String consumerId,
            java.time.Instant billFetchedOn,
            BigDecimal billAmount,
            java.time.Instant corpPaymentOn,
            String corpId,
            String corpName,
            String corpPaidUserId,
            String corpPaymentStatus,
            String billAssignedTo,
            String billAssignedToId,
            String billAssignedToName,
            String billAssignedToStatus,
            java.time.Instant billAssignedOn,
            java.time.Instant billPaidOn,
            String transactionReferenceNumber,
            String bbpsExternalReference,
            boolean hasPaymentProof,
            String verifiedBy,
            String verifiedById,
            java.time.Instant verifiedOn,
            boolean verified,
            String orgStatus,
            String vendorStage,
            boolean awaitingChecker,
            boolean canSettle) {

        static BillPaymentTableDto from(
                com.b2bfintech.billing.repository.BillPaymentRow row,
                boolean awaitingChecker,
                boolean canSettle) {
            return new BillPaymentTableDto(
                    row.id().toString(),
                    row.billFetchId().toString(),
                    row.billId(),
                    row.operatorName(),
                    row.consumerId(),
                    row.billFetchedOn(),
                    row.billAmount(),
                    row.corpPaymentOn(),
                    row.corpId(),
                    row.corpName(),
                    row.corpPaidUserId(),
                    row.corpPaymentStatus().name(),
                    row.billAssignedTo().name(),
                    row.billAssignedToId(),
                    row.billAssignedToName(),
                    row.billAssignedToStatus().name(),
                    row.billAssignedOn(),
                    row.billPaidOn(),
                    row.transactionReferenceNumber(),
                    row.bbpsExternalReference(),
                    row.paymentProof() != null && !row.paymentProof().isBlank(),
                    row.verifiedBy(),
                    row.verifiedById(),
                    row.verifiedOn(),
                    row.verified(),
                    row.orgStatus().name(),
                    row.vendorStage() == null ? null : row.vendorStage().name(),
                    awaitingChecker,
                    canSettle);
        }
    }
}
