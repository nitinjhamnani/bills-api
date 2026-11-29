package com.b2bfintech.app.controller;

import com.b2bfintech.app.service.CashbackWalletService;
import com.b2bfintech.common.security.AuthenticatedUser;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/paytrix/cashback-wallets")
@PreAuthorize("hasRole('ORGANISATION_ADMIN')")
public class CashbackWalletController {

    private final CashbackWalletService wallets;

    public CashbackWalletController(CashbackWalletService wallets) {
        this.wallets = wallets;
    }

    @GetMapping
    public List<CashbackWalletService.WalletView> list() {
        return wallets.all();
    }

    @PostMapping("/{id}/approve")
    public CashbackWalletService.WalletView approve(
            @PathVariable UUID id, @RequestBody(required = false) Decision body,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        Decision decision = body == null ? new Decision(null, null, null) : body;
        return wallets.approve(id, decision.mode(), decision.reference(), decision.paidOn(), principal);
    }

    @PostMapping("/{id}/reject")
    public CashbackWalletService.WalletView reject(
            @PathVariable UUID id, @AuthenticationPrincipal AuthenticatedUser principal) {
        return wallets.reject(id, principal);
    }

    public record Decision(
            String mode,
            String reference,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate paidOn) {
    }
}
