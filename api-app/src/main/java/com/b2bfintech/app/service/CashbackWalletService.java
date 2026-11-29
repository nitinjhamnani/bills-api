package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.entity.CashbackPayment;
import com.b2bfintech.billing.entity.CashbackRedeemRequest;
import com.b2bfintech.billing.repository.BillPaymentRepository;
import com.b2bfintech.billing.repository.CashbackPaymentRepository;
import com.b2bfintech.billing.repository.CashbackRedeemRequestRepository;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.common.security.AuthenticatedUser;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.repository.AppUserRepository;
import com.b2bfintech.organisation.service.ClientService;
import com.b2bfintech.wallet.entity.LedgerEntry;
import com.b2bfintech.wallet.service.WalletService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Every cashback row is an earning. A redeem request holds part of that balance until a Paytrix
 * admin adds it to the corporate bill wallet or records a bank payment made outside the app.
 */
@Service
public class CashbackWalletService {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private final CashbackPaymentRepository payments;
    private final CashbackRedeemRequestRepository redeems;
    private final BillPaymentRepository billPayments;
    private final WalletService walletService;
    private final ClientService clients;
    private final AppUserRepository users;

    public CashbackWalletService(
            CashbackPaymentRepository payments, CashbackRedeemRequestRepository redeems,
            BillPaymentRepository billPayments, WalletService walletService,
            ClientService clients, AppUserRepository users) {
        this.payments = payments;
        this.redeems = redeems;
        this.billPayments = billPayments;
        this.walletService = walletService;
        this.clients = clients;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public WalletView forCorporate(String corporateId) {
        List<CashbackPayment> credits = payments.findByCorporateIdAndPayeeTypeOrderByBillPaidOnDesc(
                corporateId, CashbackPayment.PayeeType.CORPORATE);
        List<CashbackRedeemRequest> activity = redeems.findByCorporateIdAndOwnerTypeOrderByRequestedAtDesc(
                corporateId, CashbackRedeemRequest.OwnerType.CORPORATE);
        return view(CashbackRedeemRequest.OwnerType.CORPORATE, corporateId, null,
                corporateName(corporateId, credits), credits, activity);
    }

    @Transactional(readOnly = true)
    public WalletView forSalesperson(String userId) {
        List<CashbackPayment> credits = payments.findByAgentUserIdAndPayeeTypeOrderByBillPaidOnDesc(
                userId, CashbackPayment.PayeeType.AGENT);
        List<CashbackRedeemRequest> activity = redeems.findByAgentUserIdOrderByRequestedAtDesc(userId);
        return view(CashbackRedeemRequest.OwnerType.AGENT, null, userId,
                agentName(userId, credits), credits, activity);
    }

    @Transactional(readOnly = true)
    public List<WalletView> all() {
        List<CashbackPayment> credits = payments.findAllByOrderByBillPaidOnDesc();
        List<CashbackRedeemRequest> activity = redeems.findAllByOrderByRequestedAtDesc();
        Set<String> corporateIds = new LinkedHashSet<>();
        credits.stream()
                .filter(row -> row.getPayeeType() == CashbackPayment.PayeeType.CORPORATE)
                .forEach(row -> corporateIds.add(row.getCorporateId()));
        activity.stream()
                .filter(row -> row.getOwnerType() == CashbackRedeemRequest.OwnerType.CORPORATE)
                .forEach(row -> corporateIds.add(row.getCorporateId()));
        Set<String> agentIds = new LinkedHashSet<>();
        credits.stream()
                .filter(row -> row.getPayeeType() == CashbackPayment.PayeeType.AGENT && row.getAgentUserId() != null)
                .forEach(row -> agentIds.add(row.getAgentUserId()));
        activity.stream()
                .filter(row -> row.getOwnerType() == CashbackRedeemRequest.OwnerType.AGENT)
                .forEach(row -> agentIds.add(row.getAgentUserId()));

        List<WalletView> wallets = new ArrayList<>();
        for (String corporateId : corporateIds) {
            wallets.add(view(
                    CashbackRedeemRequest.OwnerType.CORPORATE, corporateId, null,
                    corporateName(corporateId, owned(credits, corporateId, null)),
                    owned(credits, corporateId, null),
                    ownedRequests(activity, corporateId, null)));
        }
        for (String agentId : agentIds) {
            List<CashbackPayment> rows = credits.stream()
                    .filter(row -> row.getPayeeType() == CashbackPayment.PayeeType.AGENT
                            && agentId.equals(row.getAgentUserId()))
                    .toList();
            wallets.add(view(
                    CashbackRedeemRequest.OwnerType.AGENT, null, agentId, agentName(agentId, rows),
                    rows, activity.stream().filter(row -> agentId.equals(row.getAgentUserId())).toList()));
        }
        credits.stream()
                .filter(row -> row.getPayeeType() == CashbackPayment.PayeeType.AGENT && row.getAgentUserId() == null)
                .collect(Collectors.groupingBy(CashbackPayment::getPayeeName))
                .entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> wallets.add(unlinked(entry.getKey(), entry.getValue())));
        wallets.sort(Comparator.comparing(WalletView::ownerType).thenComparing(WalletView::ownerName));
        return wallets;
    }

    @Transactional
    public WalletView requestCorporate(String corporateId, String amountText, String requestType, String userId) {
        CashbackRedeemRequest.RequestType type = requestType(requestType);
        CashbackRedeemRequest request = newRequest(
                CashbackRedeemRequest.OwnerType.CORPORATE, corporateId, null, type, amountText, userId);
        redeems.save(request);
        return forCorporate(corporateId);
    }

    @Transactional
    public WalletView requestAgent(String userId, String amountText) {
        if (userId == null || userId.isBlank()) {
            throw new BadRequestException("This cashback is not linked to a salesperson");
        }
        CashbackRedeemRequest request = newRequest(
                CashbackRedeemRequest.OwnerType.AGENT, null, userId,
                CashbackRedeemRequest.RequestType.BANK_SETTLEMENT, amountText, userId);
        redeems.save(request);
        return forSalesperson(userId);
    }

    @Transactional
    public WalletView approve(UUID id, String mode, String reference, LocalDate paidOn, AuthenticatedUser actor) {
        CashbackRedeemRequest request = open(id);
        if (request.getRequestType() == CashbackRedeemRequest.RequestType.BANK_SETTLEMENT) {
            request.setPaymentMode(required(mode, "Enter how this cashback was paid", 40));
            request.setPaymentReferenceId(required(reference, "Enter the payment reference", 120));
            if (paidOn == null) {
                throw new BadRequestException("Enter the payment date");
            }
            request.setPaymentMadeOn(paidOn.atStartOfDay(INDIA).toInstant());
        } else {
            walletService.credit(
                    request.getCorporateId(), request.getAmount(), LedgerEntry.CASHBACK,
                    actor == null ? null : actor.userId(), "Cashback added to the bill wallet");
        }
        decide(request, CashbackRedeemRequest.Status.APPROVED, actor);
        return ownerView(request);
    }

    @Transactional
    public WalletView reject(UUID id, AuthenticatedUser actor) {
        CashbackRedeemRequest request = open(id);
        decide(request, CashbackRedeemRequest.Status.REJECTED, actor);
        return ownerView(request);
    }

    private WalletView ownerView(CashbackRedeemRequest request) {
        return request.getOwnerType() == CashbackRedeemRequest.OwnerType.CORPORATE
                ? forCorporate(request.getCorporateId())
                : forSalesperson(request.getAgentUserId());
    }

    private CashbackRedeemRequest open(UUID id) {
        CashbackRedeemRequest request = redeems.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cashback request not found"));
        if (request.getStatus() != CashbackRedeemRequest.Status.PENDING) {
            throw new BadRequestException("This request has already been decided");
        }
        return request;
    }

    private void decide(CashbackRedeemRequest request, CashbackRedeemRequest.Status status, AuthenticatedUser actor) {
        request.setStatus(status);
        request.setDecidedAt(Instant.now());
        request.setDecidedById(actor == null ? null : actor.userId());
        redeems.save(request);
    }

    private CashbackRedeemRequest newRequest(
            CashbackRedeemRequest.OwnerType ownerType, String corporateId, String agentUserId,
            CashbackRedeemRequest.RequestType type, String amountText, String userId) {
        BigDecimal amount = parseAmount(amountText);
        BigDecimal remaining = ownerType == CashbackRedeemRequest.OwnerType.CORPORATE
                ? remainingForCorporate(corporateId) : remainingForAgent(agentUserId);
        if (remaining.signum() <= 0) {
            throw new BadRequestException("There is no cashback available to request");
        }
        if (amount.compareTo(remaining) > 0) {
            refuse(remaining);
        }
        CashbackRedeemRequest request = new CashbackRedeemRequest();
        request.setOwnerType(ownerType);
        request.setCorporateId(corporateId);
        request.setAgentUserId(agentUserId);
        request.setRequestType(type);
        request.setAmount(amount);
        request.setStatus(CashbackRedeemRequest.Status.PENDING);
        request.setRequestedById(userId);
        request.setRequestedAt(Instant.now());
        return request;
    }

    private BigDecimal remainingForCorporate(String corporateId) {
        return remaining(
                payments.sumForCorporate(corporateId, CashbackPayment.PayeeType.CORPORATE),
                redeems.sumForCorporate(corporateId, CashbackRedeemRequest.OwnerType.CORPORATE, CashbackRedeemRequest.Status.PENDING),
                redeems.sumForCorporate(corporateId, CashbackRedeemRequest.OwnerType.CORPORATE, CashbackRedeemRequest.Status.APPROVED));
    }

    private BigDecimal remainingForAgent(String userId) {
        return remaining(
                payments.sumForAgent(userId, CashbackPayment.PayeeType.AGENT),
                redeems.sumForAgent(userId, CashbackRedeemRequest.Status.PENDING),
                redeems.sumForAgent(userId, CashbackRedeemRequest.Status.APPROVED));
    }

    private WalletView unlinked(String payeeName, List<CashbackPayment> credits) {
        BigDecimal earned = credits.stream()
                .map(CashbackPayment::getCashbackAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new WalletView(
                "AGENT", null, null, payeeName, false,
                money(earned), money(BigDecimal.ZERO), money(earned),
                creditRows(credits), List.of());
    }

    private WalletView view(
            CashbackRedeemRequest.OwnerType ownerType, String corporateId, String agentUserId, String ownerName,
            List<CashbackPayment> credits, List<CashbackRedeemRequest> activity) {
        BigDecimal earned = credits.stream().map(CashbackPayment::getCashbackAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal pending = sum(activity, CashbackRedeemRequest.Status.PENDING);
        BigDecimal approved = sum(activity, CashbackRedeemRequest.Status.APPROVED);
        return new WalletView(
                ownerType.name(), corporateId, agentUserId, ownerName, agentUserId != null || corporateId != null,
                money(earned), money(pending), remaining(earned, pending, approved),
                creditRows(credits), activity.stream().map(this::activity).toList());
    }

    private List<Credit> creditRows(List<CashbackPayment> credits) {
        Map<UUID, BillPayment> bills = billPayments.findAllById(
                        credits.stream().map(CashbackPayment::getBillPaymentId).distinct().toList())
                .stream()
                .collect(Collectors.toMap(BillPayment::getId, Function.identity()));
        return credits.stream().map(row -> {
            BillPayment bill = bills.get(row.getBillPaymentId());
            return new Credit(
                    row.getId(),
                    bill == null ? null : bill.getOperatorName(),
                    bill == null ? row.getPayeeName() : bill.getCorpName(),
                    row.getBillAmount(), row.getCashbackPercent(), row.getCashbackAmount(), row.getBillPaidOn());
        }).toList();
    }

    private Activity activity(CashbackRedeemRequest request) {
        return new Activity(
                request.getId(), request.getRequestType().name(), request.getAmount(), request.getStatus().name(),
                request.getRequestedAt(), request.getDecidedAt(), request.getPaymentMode(),
                request.getPaymentReferenceId(), request.getPaymentMadeOn());
    }

    private static List<CashbackPayment> owned(List<CashbackPayment> credits, String corporateId, String agentUserId) {
        return credits.stream()
                .filter(row -> corporateId.equals(row.getCorporateId())
                        && row.getPayeeType() == CashbackPayment.PayeeType.CORPORATE)
                .toList();
    }

    private static List<CashbackRedeemRequest> ownedRequests(
            List<CashbackRedeemRequest> activity, String corporateId, String agentUserId) {
        return activity.stream()
                .filter(row -> row.getOwnerType() == CashbackRedeemRequest.OwnerType.CORPORATE
                        && corporateId.equals(row.getCorporateId()))
                .toList();
    }

    private String corporateName(String corporateId, List<CashbackPayment> credits) {
        try {
            Client client = clients.getById(corporateId);
            if (client.getClientName() != null && !client.getClientName().isBlank()) {
                return client.getClientName();
            }
        } catch (ResourceNotFoundException ignored) {
            // The earning rows still name the company.
        }
        return credits.isEmpty() ? corporateId : credits.get(0).getPayeeName();
    }

    private String agentName(String userId, List<CashbackPayment> credits) {
        return users.findById(userId)
                .map(user -> user.getName() == null || user.getName().isBlank() ? userId : user.getName())
                .orElseGet(() -> credits.isEmpty() ? userId : credits.get(0).getPayeeName());
    }

    private static BigDecimal sum(List<CashbackRedeemRequest> activity, CashbackRedeemRequest.Status status) {
        return activity.stream()
                .filter(row -> row.getStatus() == status)
                .map(CashbackRedeemRequest::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal remaining(BigDecimal earned, BigDecimal pending, BigDecimal approved) {
        BigDecimal left = money(earned).subtract(money(pending)).subtract(money(approved));
        return left.signum() < 0 ? money(BigDecimal.ZERO) : left;
    }

    private static void refuse(BigDecimal remaining) {
        throw new BadRequestException("You can request up to " + rupees(remaining));
    }

    private static BigDecimal parseAmount(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BadRequestException("Enter an amount");
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(raw.trim()).setScale(2, RoundingMode.UNNECESSARY);
        } catch (NumberFormatException | ArithmeticException ex) {
            throw new BadRequestException("Enter the amount in rupees and paise");
        }
        if (amount.signum() <= 0) {
            throw new BadRequestException("Enter an amount greater than zero");
        }
        return amount;
    }

    private static CashbackRedeemRequest.RequestType requestType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BadRequestException("Choose whether to add this to the bill wallet or settle it to a bank account");
        }
        try {
            return CashbackRedeemRequest.RequestType.valueOf(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Choose whether to add this to the bill wallet or settle it to a bank account");
        }
    }

    private static String required(String value, String missing, int max) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException(missing);
        }
        String trimmed = value.trim();
        if (trimmed.length() > max) {
            throw new BadRequestException(missing);
        }
        return trimmed;
    }

    private static BigDecimal money(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    private static String rupees(BigDecimal amount) {
        return "₹" + money(amount).toPlainString();
    }

    public record WalletView(
            String ownerType, String corporateId, String agentUserId, String ownerName, boolean linked,
            BigDecimal earned, BigDecimal pendingApproval, BigDecimal remaining,
            List<Credit> credits, List<Activity> activity) {
    }

    public record Credit(
            UUID id, String operatorName, String corporateName, BigDecimal billAmount,
            BigDecimal cashbackPercent, BigDecimal cashbackAmount, Instant billPaidOn) {
    }

    public record Activity(
            UUID id, String requestType, BigDecimal amount, String status, Instant requestedAt, Instant decidedAt,
            String paymentMode, String paymentReferenceId, Instant paymentMadeOn) {
    }
}
