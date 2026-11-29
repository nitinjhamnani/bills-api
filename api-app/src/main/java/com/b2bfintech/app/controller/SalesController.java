package com.b2bfintech.app.controller;

import com.b2bfintech.app.service.CashbackReportService;
import com.b2bfintech.app.service.CashbackSummaryService;
import com.b2bfintech.app.service.CashbackWalletService;
import com.b2bfintech.app.service.SalesPortfolioService;
import com.b2bfintech.app.service.SalesPortfolioService.CorporateSummary;
import com.b2bfintech.app.service.SalesPortfolioService.SalesBill;
import com.b2bfintech.app.service.SalesPortfolioService.SalesDashboard;
import com.b2bfintech.app.service.SalesPortfolioService.SalesPaidReport;
import com.b2bfintech.common.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** A sales person reads only the corporates assigned to them. */
@RestController
@RequestMapping("/api/v1/paytrix/sales")
@PreAuthorize("hasRole('SALES')")
public class SalesController {

    private final SalesPortfolioService salesPortfolioService;
    private final CashbackSummaryService cashbackSummaryService;
    private final CashbackWalletService cashbackWalletService;
    private final CashbackReportService cashbackReportService;

    public SalesController(
            SalesPortfolioService salesPortfolioService, CashbackSummaryService cashbackSummaryService,
            CashbackWalletService cashbackWalletService, CashbackReportService cashbackReportService) {
        this.salesPortfolioService = salesPortfolioService;
        this.cashbackSummaryService = cashbackSummaryService;
        this.cashbackWalletService = cashbackWalletService;
        this.cashbackReportService = cashbackReportService;
    }

    @GetMapping("/cashback-summary")
    public CashbackSummaryService.Summary cashback(@AuthenticationPrincipal AuthenticatedUser principal) {
        return cashbackSummaryService.forSalesperson(userId(principal));
    }

    @GetMapping("/cashback-wallet")
    public CashbackWalletService.WalletView wallet(@AuthenticationPrincipal AuthenticatedUser principal) {
        return cashbackWalletService.forSalesperson(userId(principal));
    }

    @PostMapping("/cashback-wallet/redeem")
    public CashbackWalletService.WalletView redeem(
            @Valid @RequestBody RedeemBody body, @AuthenticationPrincipal AuthenticatedUser principal) {
        return cashbackWalletService.requestAgent(userId(principal), body.amount());
    }

    @GetMapping("/dashboard")
    public SalesDashboard dashboard(@AuthenticationPrincipal AuthenticatedUser principal) {
        return salesPortfolioService.dashboard(userId(principal));
    }

    @GetMapping("/cashback-statement")
    public CashbackReportService.Statement cashbackStatement(
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        ReportDtos.DateRange range = ReportDtos.parseRange(from, to, 30);
        return cashbackReportService.forSalesperson(userId(principal), range.from(), range.to());
    }

    @GetMapping("/paid-bills")
    public SalesPaidReport paidBills(
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) List<String> clientId,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        ReportDtos.DateRange range = ReportDtos.parseRange(from, to, 30);
        return salesPortfolioService.paidInRange(userId(principal), range.from(), range.to(), clientId);
    }

    @GetMapping("/corporates/{clientId}")
    public CorporateSummary corporate(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable String clientId) {
        return salesPortfolioService.corporate(userId(principal), clientId);
    }

    @GetMapping("/corporates/{clientId}/bills")
    public List<SalesBill> bills(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable String clientId) {
        return salesPortfolioService.bills(userId(principal), clientId);
    }

    private static String userId(AuthenticatedUser principal) {
        return principal.userId();
    }

    public record RedeemBody(@NotBlank String amount) {
    }
}
