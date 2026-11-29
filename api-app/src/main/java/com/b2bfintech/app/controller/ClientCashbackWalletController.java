package com.b2bfintech.app.controller;

import com.b2bfintech.app.service.CashbackWalletService;
import com.b2bfintech.common.security.AuthenticatedUser;
import com.b2bfintech.common.security.ClientScopeGuard;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/clients/{clientId}/cashback-wallet")
@PreAuthorize("hasRole('CORP_ADMIN')")
public class ClientCashbackWalletController {

    private final CashbackWalletService wallets;

    public ClientCashbackWalletController(CashbackWalletService wallets) {
        this.wallets = wallets;
    }

    @GetMapping
    public CashbackWalletService.WalletView wallet(
            @PathVariable String clientId, @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCorporateAccess(principal, clientId);
        return wallets.forCorporate(clientId);
    }

    @PostMapping("/redeem")
    public CashbackWalletService.WalletView redeem(
            @PathVariable String clientId, @Valid @RequestBody RedeemBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        ClientScopeGuard.assertCorporateAccess(principal, clientId);
        return wallets.requestCorporate(clientId, body.amount(), body.requestType(), principal.userId());
    }

    public record RedeemBody(@NotBlank String amount, String requestType) {
    }
}
