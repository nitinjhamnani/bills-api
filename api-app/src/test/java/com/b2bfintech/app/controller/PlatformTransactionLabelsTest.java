package com.b2bfintech.app.controller;

import com.b2bfintech.wallet.entity.LedgerEntry;
import com.b2bfintech.wallet.entity.PlatformTransaction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlatformTransactionLabelsTest {

    @Test
    void cashbackPlatformTransactionsUseRewardsTerminologyInsteadOfRefundFallback() {
        assertEquals(
                "Rewards added to the bill wallet",
                PlatformTransactionLabels.what("CASHBACK", PlatformTransaction.Type.DEBIT));
        assertEquals(
                "Rewards reversal",
                PlatformTransactionLabels.what("CASHBACK", PlatformTransaction.Type.CREDIT));
    }

    @Test
    void walletLedgerEntryDescribesCashbackCategoryAsRewards() {
        LedgerEntry credit = new LedgerEntry();
        credit.setCategory(LedgerEntry.CASHBACK);
        credit.setEntryType(LedgerEntry.EntryType.CREDIT);
        assertEquals("Rewards added to the bill wallet", credit.describe());

        LedgerEntry debit = new LedgerEntry();
        debit.setCategory(LedgerEntry.CASHBACK);
        debit.setEntryType(LedgerEntry.EntryType.DEBIT);
        assertEquals("Rewards reversal", debit.describe());
    }
}
