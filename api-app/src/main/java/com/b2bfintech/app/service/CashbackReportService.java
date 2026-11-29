package com.b2bfintech.app.service;

import com.b2bfintech.app.service.CashbackWalletService.Activity;
import com.b2bfintech.app.service.CashbackWalletService.Credit;
import com.b2bfintech.app.service.CashbackWalletService.WalletView;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Read-only cashback statement and wallet summary. Does not move wallet or platform money. */
@Service
public class CashbackReportService {

    private static final int MAX_LINES = 5000;

    private final CashbackWalletService wallets;

    public CashbackReportService(CashbackWalletService wallets) {
        this.wallets = wallets;
    }

    @Transactional(readOnly = true)
    public Statement forCorporate(String corporateId, Instant from, Instant to) {
        return statement(List.of(wallets.forCorporate(corporateId)), from, to, List.of());
    }

    @Transactional(readOnly = true)
    public Statement forSalesperson(String userId, Instant from, Instant to) {
        return statement(List.of(wallets.forSalesperson(userId)), from, to, List.of());
    }

    @Transactional(readOnly = true)
    public Statement forPaytrix(Instant from, Instant to, String owner) {
        List<WalletView> all = wallets.all();
        List<OwnerOption> owners = all.stream().map(CashbackReportService::ownerOption).toList();
        return statement(all.stream().filter(wallet -> matches(wallet, owner)).toList(), from, to, owners);
    }

    @Transactional(readOnly = true)
    public List<SummaryRow> summary(Instant from, Instant to) {
        return wallets.all().stream()
                .sorted(Comparator
                        .comparing((WalletView wallet) -> "CORPORATE".equals(wallet.ownerType()) ? 0 : 1)
                        .thenComparing(WalletView::ownerName, String.CASE_INSENSITIVE_ORDER))
                .map(wallet -> new SummaryRow(
                        ownerKey(wallet),
                        wallet.ownerType(),
                        wallet.ownerName(),
                        wallet.linked(),
                        earnedIn(wallet, from, to),
                        redeemedIn(wallet, from, to),
                        money(wallet.pendingApproval()),
                        money(wallet.remaining())))
                .toList();
    }

    private static Statement statement(List<WalletView> wallets, Instant from, Instant to, List<OwnerOption> owners) {
        List<Movement> movements = new ArrayList<>();
        for (WalletView wallet : wallets) {
            for (Credit credit : wallet.credits()) {
                if (credit.billPaidOn() == null || credit.cashbackAmount() == null) continue;
                movements.add(new Movement(
                        credit.billPaidOn(), true, credit.cashbackAmount(), ownerKey(wallet),
                        wallet.ownerType(), wallet.ownerName(), creditDetail(credit)));
            }
            for (Activity activity : wallet.activity()) {
                if (!"APPROVED".equals(activity.status()) || activity.amount() == null) continue;
                Instant at = activity.paymentMadeOn() != null
                        ? activity.paymentMadeOn()
                        : activity.decidedAt() != null ? activity.decidedAt() : activity.requestedAt();
                if (at == null) continue;
                movements.add(new Movement(
                        at, false, activity.amount(), ownerKey(wallet),
                        wallet.ownerType(), wallet.ownerName(), debitDetail(activity)));
            }
        }
        movements.sort(Comparator.comparing(Movement::at).thenComparing(movement -> movement.credit() ? 0 : 1));

        Map<String, BigDecimal> balances = new LinkedHashMap<>();
        for (Movement movement : movements) {
            if (!movement.at().isBefore(from)) break;
            balances.put(movement.ownerKey(), apply(balances.getOrDefault(movement.ownerKey(), BigDecimal.ZERO), movement));
        }
        BigDecimal opening = balances.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal earned = BigDecimal.ZERO;
        BigDecimal redeemed = BigDecimal.ZERO;
        List<Line> lines = new ArrayList<>();
        for (Movement movement : movements) {
            if (movement.at().isBefore(from) || !movement.at().isBefore(to)) continue;
            BigDecimal balance = apply(balances.getOrDefault(movement.ownerKey(), BigDecimal.ZERO), movement);
            balances.put(movement.ownerKey(), balance);
            if (movement.credit()) earned = earned.add(movement.amount());
            else redeemed = redeemed.add(movement.amount());
            if (lines.size() < MAX_LINES) {
                lines.add(new Line(
                        movement.at(),
                        movement.credit() ? "CREDIT" : "DEBIT",
                        movement.ownerType(),
                        movement.ownerName(),
                        movement.detail(),
                        movement.credit() ? money(movement.amount()) : null,
                        movement.credit() ? null : money(movement.amount()),
                        balance));
            }
        }
        BigDecimal closing = balances.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Statement(money(opening), money(earned), money(redeemed), money(closing), lines, owners);
    }

    private static BigDecimal earnedIn(WalletView wallet, Instant from, Instant to) {
        return money(wallet.credits().stream()
                .filter(credit -> credit.billPaidOn() != null && inRange(credit.billPaidOn(), from, to))
                .map(Credit::cashbackAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static BigDecimal redeemedIn(WalletView wallet, Instant from, Instant to) {
        return money(wallet.activity().stream()
                .filter(activity -> "APPROVED".equals(activity.status()))
                .filter(activity -> {
                    Instant at = activity.paymentMadeOn() != null
                            ? activity.paymentMadeOn()
                            : activity.decidedAt() != null ? activity.decidedAt() : activity.requestedAt();
                    return at != null && inRange(at, from, to);
                })
                .map(Activity::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static boolean inRange(Instant at, Instant from, Instant to) {
        return !at.isBefore(from) && at.isBefore(to);
    }

    private static boolean matches(WalletView wallet, String owner) {
        return owner == null || owner.isBlank() || "ALL".equalsIgnoreCase(owner) || ownerKey(wallet).equals(owner);
    }

    static String ownerKey(WalletView wallet) {
        if ("CORPORATE".equals(wallet.ownerType())) return "CORPORATE:" + wallet.corporateId();
        if (wallet.agentUserId() != null && !wallet.agentUserId().isBlank()) return "AGENT:" + wallet.agentUserId();
        return "UNLINKED:" + wallet.ownerName();
    }

    private static OwnerOption ownerOption(WalletView wallet) {
        return new OwnerOption(ownerKey(wallet), wallet.ownerType(), wallet.ownerName());
    }

    private static BigDecimal apply(BigDecimal balance, Movement movement) {
        BigDecimal next = movement.credit() ? balance.add(movement.amount()) : balance.subtract(movement.amount());
        return money(next);
    }

    private static String creditDetail(Credit credit) {
        String who = credit.operatorName() == null || credit.operatorName().isBlank()
                ? "Cashback earned" : credit.operatorName();
        return who + " · Bill ₹" + money(credit.billAmount()).toPlainString()
                + " · " + percent(credit.cashbackPercent());
    }

    private static String debitDetail(Activity activity) {
        if ("ADD_TO_WALLET".equals(activity.requestType())) return "Added to bill wallet";
        String extra = join(activity.paymentMode(), activity.paymentReferenceId());
        return extra.isBlank() ? "Bank settlement" : "Bank settlement · " + extra;
    }

    private static String join(String left, String right) {
        if (left == null || left.isBlank()) return right == null ? "" : right;
        if (right == null || right.isBlank()) return left;
        return left + " · " + right;
    }

    private static String percent(BigDecimal value) {
        if (value == null) return "0%";
        return value.stripTrailingZeros().toPlainString() + "%";
    }

    private static BigDecimal money(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    private record Movement(
            Instant at, boolean credit, BigDecimal amount, String ownerKey,
            String ownerType, String ownerName, String detail) {
    }

    public record Statement(
            BigDecimal openingBalance, BigDecimal earned, BigDecimal redeemed, BigDecimal closingBalance,
            List<Line> lines, List<OwnerOption> owners) {
    }

    public record Line(
            Instant at, String entry, String ownerType, String ownerName, String detail,
            BigDecimal credit, BigDecimal debit, BigDecimal balance) {
    }

    public record OwnerOption(String key, String ownerType, String ownerName) {
    }

    public record SummaryRow(
            String ownerKey, String ownerType, String ownerName, boolean linked,
            BigDecimal earnedInPeriod, BigDecimal redeemedInPeriod,
            BigDecimal pendingNow, BigDecimal availableNow) {
    }
}
