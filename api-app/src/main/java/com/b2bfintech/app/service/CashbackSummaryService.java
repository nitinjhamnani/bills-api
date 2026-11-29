package com.b2bfintech.app.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/** The three cashback figures shown on a dashboard: earned, waiting on approval, and still available. */
@Service
public class CashbackSummaryService {

    private final CashbackWalletService wallets;

    public CashbackSummaryService(CashbackWalletService wallets) {
        this.wallets = wallets;
    }

    @Transactional(readOnly = true)
    public Summary forCorporate(String corporateId) {
        return summary(wallets.forCorporate(corporateId));
    }

    @Transactional(readOnly = true)
    public Summary forSalesperson(String userId) {
        return summary(wallets.forSalesperson(userId));
    }

    private static Summary summary(CashbackWalletService.WalletView wallet) {
        return new Summary(wallet.earned(), wallet.pendingApproval(), wallet.remaining());
    }

    public record Summary(BigDecimal earned, BigDecimal pendingApproval, BigDecimal remaining) {
    }
}
