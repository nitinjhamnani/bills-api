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
import com.b2bfintech.organisation.entity.AppUser;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.repository.AppUserRepository;
import com.b2bfintech.organisation.repository.CorpDetailsRepository;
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
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Every reward row is an earning. A redeem request holds part of that balance until a Paytrix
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
    private final CorpDetailsRepository corpDetailsRepository;
    private final AppUserRepository users;

    public CashbackWalletService(
            CashbackPaymentRepository payments, CashbackRedeemRequestRepository redeems,
            BillPaymentRepository billPayments, WalletService walletService,
            ClientService clients, CorpDetailsRepository corpDetailsRepository, AppUserRepository users) {
        this.payments = payments;
        this.redeems = redeems;
        this.billPayments = billPayments;
        this.walletService = walletService;
        this.clients = clients;
        this.corpDetailsRepository = corpDetailsRepository;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public WalletView forCorporate(String corporateId) {
        List<CashbackPayment> credits = payments.findByCorporateIdAndPayeeTypeOrderByBillPaidOnDesc(
                corporateId, CashbackPayment.PayeeType.CORPORATE);
        List<CashbackRedeemRequest> activity = redeems.findByCorporateIdAndOwnerTypeOrderByRequestedAtDesc(
                corporateId, CashbackRedeemRequest.OwnerType.CORPORATE);
        return view(CashbackRedeemRequest.OwnerType.CORPORATE, corporateId, null,
                corporateName(corporateId, credits), credits, activity, loadBills(credits));
    }

    @Transactional(readOnly = true)
    public WalletView forSalesperson(String userId) {
        List<CashbackPayment> credits = payments.findByAgentUserIdAndPayeeTypeOrderByBillPaidOnDesc(
                userId, CashbackPayment.PayeeType.AGENT);
        List<CashbackRedeemRequest> activity = redeems.findByAgentUserIdOrderByRequestedAtDesc(userId);
        return view(CashbackRedeemRequest.OwnerType.AGENT, null, userId,
                agentName(userId, credits), credits, activity, loadBills(credits));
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
                .filter(row -> row.getOwnerType() == CashbackRedeemRequest.OwnerType.AGENT && row.getAgentUserId() != null)
                .forEach(row -> agentIds.add(row.getAgentUserId()));

        Map<String, String> corporateNames = corporateIds.isEmpty()
                ? Map.of()
                : clients.findByIds(corporateIds).stream()
                        .filter(c -> c.getId() != null && c.getClientName() != null && !c.getClientName().isBlank())
                        .collect(Collectors.toMap(Client::getId, Client::getClientName, (left, right) -> left));
        Map<String, String> agentNames = agentIds.isEmpty()
                ? Map.of()
                : users.findAllById(agentIds).stream()
                        .filter(u -> u.getUserId() != null && u.getName() != null && !u.getName().isBlank())
                        .collect(Collectors.toMap(AppUser::getUserId, AppUser::getName, (left, right) -> left));
        Map<UUID, BillPayment> bills = loadBills(credits);

        Map<String, List<CashbackPayment>> corporateCredits = credits.stream()
                .filter(row -> row.getPayeeType() == CashbackPayment.PayeeType.CORPORATE && row.getCorporateId() != null)
                .collect(Collectors.groupingBy(CashbackPayment::getCorporateId));
        Map<String, List<CashbackRedeemRequest>> corporateActivity = activity.stream()
                .filter(row -> row.getOwnerType() == CashbackRedeemRequest.OwnerType.CORPORATE && row.getCorporateId() != null)
                .collect(Collectors.groupingBy(CashbackRedeemRequest::getCorporateId));
        Map<String, List<CashbackPayment>> agentCredits = credits.stream()
                .filter(row -> row.getPayeeType() == CashbackPayment.PayeeType.AGENT && row.getAgentUserId() != null)
                .collect(Collectors.groupingBy(CashbackPayment::getAgentUserId));
        Map<String, List<CashbackRedeemRequest>> agentActivity = activity.stream()
                .filter(row -> row.getOwnerType() == CashbackRedeemRequest.OwnerType.AGENT && row.getAgentUserId() != null)
                .collect(Collectors.groupingBy(CashbackRedeemRequest::getAgentUserId));

        List<WalletView> wallets = new ArrayList<>();
        for (String corporateId : corporateIds) {
            List<CashbackPayment> ownedCredits = corporateCredits.getOrDefault(corporateId, List.of());
            List<CashbackRedeemRequest> ownedRequests = corporateActivity.getOrDefault(corporateId, List.of());
            String name = corporateNames.getOrDefault(
                    corporateId,
                    ownedCredits.isEmpty() ? corporateId : ownedCredits.get(0).getPayeeName());
            wallets.add(view(
                    CashbackRedeemRequest.OwnerType.CORPORATE, corporateId, null,
                    name, ownedCredits, ownedRequests, bills));
        }
        for (String agentId : agentIds) {
            List<CashbackPayment> rows = agentCredits.getOrDefault(agentId, List.of());
            List<CashbackRedeemRequest> ownedRequests = agentActivity.getOrDefault(agentId, List.of());
            String name = agentNames.getOrDefault(
                    agentId,
                    rows.isEmpty() ? agentId : rows.get(0).getPayeeName());
            wallets.add(view(
                    CashbackRedeemRequest.OwnerType.AGENT, null, agentId,
                    name, rows, ownedRequests, bills));
        }
        credits.stream()
                .filter(row -> row.getPayeeType() == CashbackPayment.PayeeType.AGENT && row.getAgentUserId() == null)
                .collect(Collectors.groupingBy(CashbackPayment::getPayeeName))
                .entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> wallets.add(unlinked(entry.getKey(), entry.getValue(), bills)));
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
            throw new BadRequestException("This reward is not linked to a salesperson");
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
        lockOwner(request.getOwnerType(), request.getCorporateId(), request.getAgentUserId());
        assertApprovableBalance(request);
        if (request.getRequestType() == CashbackRedeemRequest.RequestType.BANK_SETTLEMENT) {
            request.setPaymentMode(required(mode, "Enter how these rewards were paid", 40));
            request.setPaymentReferenceId(required(reference, "Enter the payment reference", 120));
            if (paidOn == null) {
                throw new BadRequestException("Enter the payment date");
            }
            request.setPaymentMadeOn(paidOn.atStartOfDay(INDIA).toInstant());
        } else {
            walletService.credit(
                    request.getCorporateId(), request.getAmount(), LedgerEntry.CASHBACK,
                    actor == null ? null : actor.userId(), "Rewards added to the bill wallet");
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
        CashbackRedeemRequest request = redeems.lockById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Reward request not found"));
        if (request.getStatus() != CashbackRedeemRequest.Status.PENDING) {
            throw new BadRequestException("This request has already been decided");
        }
        return request;
    }

    private void lockOwner(CashbackRedeemRequest.OwnerType ownerType, String corporateId, String agentUserId) {
        if (ownerType == CashbackRedeemRequest.OwnerType.CORPORATE) {
            corpDetailsRepository.lockById(corporateId)
                    .orElseThrow(() -> new ResourceNotFoundException("Client not found"));
            return;
        }
        users.lockById(agentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private void assertApprovableBalance(CashbackRedeemRequest request) {
        BigDecimal earned;
        BigDecimal alreadyApproved;
        if (request.getOwnerType() == CashbackRedeemRequest.OwnerType.CORPORATE) {
            earned = money(payments.sumForCorporate(request.getCorporateId(), CashbackPayment.PayeeType.CORPORATE));
            alreadyApproved = money(redeems.sumForCorporate(
                    request.getCorporateId(), CashbackRedeemRequest.OwnerType.CORPORATE, CashbackRedeemRequest.Status.APPROVED));
        } else {
            earned = money(payments.sumForAgent(request.getAgentUserId(), CashbackPayment.PayeeType.AGENT));
            alreadyApproved = money(redeems.sumForAgent(request.getAgentUserId(), CashbackRedeemRequest.Status.APPROVED));
        }
        BigDecimal unredeemed = earned.subtract(alreadyApproved);
        if (unredeemed.compareTo(money(request.getAmount())) < 0) {
            throw new BadRequestException("There are no rewards available to request");
        }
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
        lockOwner(ownerType, corporateId, agentUserId);
        BigDecimal remaining = ownerType == CashbackRedeemRequest.OwnerType.CORPORATE
                ? remainingForCorporate(corporateId) : remainingForAgent(agentUserId);
        if (remaining.signum() <= 0) {
            throw new BadRequestException("There are no rewards available to request");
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

    private WalletView unlinked(String payeeName, List<CashbackPayment> credits, Map<UUID, BillPayment> bills) {
        BigDecimal earned = credits.stream()
                .map(CashbackPayment::getCashbackAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new WalletView(
                "AGENT", null, null, payeeName, false,
                money(earned), money(BigDecimal.ZERO), money(earned),
                creditRows(credits, bills), List.of());
    }

    private WalletView view(
            CashbackRedeemRequest.OwnerType ownerType, String corporateId, String agentUserId, String ownerName,
            List<CashbackPayment> credits, List<CashbackRedeemRequest> activity, Map<UUID, BillPayment> bills) {
        BigDecimal earned = credits.stream().map(CashbackPayment::getCashbackAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal pending = sum(activity, CashbackRedeemRequest.Status.PENDING);
        BigDecimal approved = sum(activity, CashbackRedeemRequest.Status.APPROVED);
        return new WalletView(
                ownerType.name(), corporateId, agentUserId, ownerName, agentUserId != null || corporateId != null,
                money(earned), money(pending), remaining(earned, pending, approved),
                creditRows(credits, bills), activity.stream().map(this::activity).toList());
    }

    private Map<UUID, BillPayment> loadBills(List<CashbackPayment> credits) {
        List<UUID> ids = credits.stream()
                .map(CashbackPayment::getBillPaymentId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return billPayments.findAllById(ids).stream()
                .collect(Collectors.toMap(BillPayment::getId, Function.identity(), (left, right) -> left));
    }

    private List<Credit> creditRows(List<CashbackPayment> credits, Map<UUID, BillPayment> bills) {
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
