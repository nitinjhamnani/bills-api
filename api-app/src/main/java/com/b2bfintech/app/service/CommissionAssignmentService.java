package com.b2bfintech.app.service;

import com.b2bfintech.billing.entity.Bill;
import com.b2bfintech.billing.entity.BillPayment;
import com.b2bfintech.billing.entity.BillPaymentLog;
import com.b2bfintech.billing.entity.BillPaymentRejection;
import com.b2bfintech.billing.repository.BillPaymentRejectionRepository;
import com.b2bfintech.billing.repository.BillPaymentRepository;
import com.b2bfintech.billing.repository.BillRepository;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.service.ClientService;
import com.b2bfintech.organisation.entity.Commission;
import com.b2bfintech.organisation.service.CommissionService;
import com.b2bfintech.platform.repository.CategoryOperatorRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * After a corporate pays, the vendor with the highest approved, active commission for the bill's
 * operator and amount takes the bill. Bills that match nothing, or that do not fit that vendor's
 * daily limit, stay with Paytrix. An organisation admin can run the same match later for bills
 * still waiting with Paytrix.
 */
@Service
public class CommissionAssignmentService {

    private final CommissionService commissionService;
    private final ClientService clientService;
    private final BillPaymentRepository billPaymentRepository;
    private final BillRepository billRepository;
    private final BillPaymentRejectionRepository rejectionRepository;
    private final BillActivityLogService activityLogService;
    private final CategoryOperatorRepository operatorRepository;
    private final VendorDailyLimitService dailyLimitService;

    public CommissionAssignmentService(
            CommissionService commissionService, ClientService clientService,
            BillPaymentRepository billPaymentRepository, BillRepository billRepository,
            BillPaymentRejectionRepository rejectionRepository,
            BillActivityLogService activityLogService, CategoryOperatorRepository operatorRepository,
            VendorDailyLimitService dailyLimitService) {
        this.commissionService = commissionService;
        this.clientService = clientService;
        this.billPaymentRepository = billPaymentRepository;
        this.billRepository = billRepository;
        this.rejectionRepository = rejectionRepository;
        this.activityLogService = activityLogService;
        this.operatorRepository = operatorRepository;
        this.dailyLimitService = dailyLimitService;
    }

    @Transactional
    public void assignIfMatched(BillPayment payment, Bill bill, String actor) {
        assignIfMatched(payment, bill, actor, Set.of());
    }

    /** {@code excludedVendorIds} are vendors who already sent this payment back. */
    @Transactional
    public void assignIfMatched(BillPayment payment, Bill bill, String actor, Set<String> excludedVendorIds) {
        if (payment.isWithVendor() || payment.getBillAmount() == null) {
            return;
        }
        Map<String, Client> vendorCache = new HashMap<>();
        coveringCommission(payment, bill, excludedVendorIds, vendorCache)
                .ifPresent(match -> apply(payment, match, actor, vendorCache));
    }

    /** What a manual assign would do. Nothing is written. */
    @Transactional(readOnly = true)
    public List<AssignmentPlan> preview(List<UUID> paymentIds) {
        return decide(paymentIds);
    }

    /** Manually assigns the selected Paytrix bills to a chosen active vendor. */
    @Transactional
    public List<AssignmentPlan> assignToVendor(List<UUID> paymentIds, String vendorId, String actor) {
        if (paymentIds == null || paymentIds.isEmpty()) {
            throw new BadRequestException("Choose at least one bill");
        }
        Client vendor = clientService.getById(vendorId);
        if (vendor.getClientType() != Client.ClientType.VENDOR) {
            throw new BadRequestException("Selected account is not a vendor");
        }
        if (vendor.getStatus() != Client.ClientStatus.ACTIVE) {
            throw new BadRequestException("Selected vendor is not active");
        }
        LinkedHashSet<UUID> uniqueIds = new LinkedHashSet<>(paymentIds);
        BatchContext ctx = loadBatchContext(uniqueIds, false);
        List<AssignmentPlan> done = new ArrayList<>();
        for (UUID id : uniqueIds) {
            BillPayment payment = ctx.payment(id);
            Bill bill = ctx.bill(payment.getBillId());
            String blocked = blockReason(payment);
            String biller = bill.getBillerName() == null || bill.getBillerName().isBlank()
                    ? bill.getOperatorName() : bill.getBillerName();
            if (blocked != null) {
                done.add(new AssignmentPlan(
                        payment.getId(), biller, bill.getCustomerBillAccountNumber(),
                        payment.getBillAmount(), payment.getCorpName(),
                        false, null, null, null, blocked));
                continue;
            }
            Optional<String> overLimit = dailyLimitService.consume(
                    vendor.getId(), payment.getId(), payment.getBillAmount());
            if (overLimit.isPresent()) {
                done.add(new AssignmentPlan(
                        payment.getId(), biller, bill.getCustomerBillAccountNumber(),
                        payment.getBillAmount(), payment.getCorpName(),
                        false, vendor.getId(), vendor.getClientName(), null, overLimit.get()));
                continue;
            }
            Instant now = Instant.now();
            if (billPaymentRepository.assignPayment(
                    payment.getId(), BillPayment.AssignedTo.VENDOR, vendor.getId(), vendor.getClientName(), now) == 0) {
                done.add(new AssignmentPlan(
                        payment.getId(), biller, bill.getCustomerBillAccountNumber(),
                        payment.getBillAmount(), payment.getCorpName(),
                        false, null, null, null, "Already settled"));
                continue;
            }
            payment.assignToVendor(vendor.getId(), vendor.getClientName(), now);
            BigDecimal rate = currentPercent(payment, bill).orElse(null);
            String rateNote = rate != null ? " at " + percentText(rate) : "";
            activityLogService.log(payment.getBillId(), payment.getId(), BillPaymentLog.EventType.ASSIGNED,
                    "Assigned to " + vendor.getClientName() + rateNote + ".", actor);
            MoneyActionLog.record("assign", actor, payment.getId().toString());
            done.add(new AssignmentPlan(
                    payment.getId(), biller, bill.getCustomerBillAccountNumber(),
                    payment.getBillAmount(), payment.getCorpName(),
                    true, vendor.getId(), vendor.getClientName(), rate, null));
        }
        return done;
    }

    /** Assigns the selected Paytrix bills that a live commission covers. The rest stay put. */
    @Transactional
    public List<AssignmentPlan> assign(List<UUID> paymentIds, String actor) {
        if (paymentIds == null || paymentIds.isEmpty()) {
            throw new BadRequestException("Choose at least one bill");
        }
        LinkedHashSet<UUID> uniqueIds = new LinkedHashSet<>(paymentIds);
        BatchContext ctx = loadBatchContext(uniqueIds, true);
        Map<String, Client> vendorCache = new HashMap<>();
        List<AssignmentPlan> done = new ArrayList<>();
        for (UUID id : uniqueIds) {
            BillPayment payment = ctx.payment(id);
            Bill bill = ctx.bill(payment.getBillId());
            Set<String> excluded = ctx.excludedFor(payment.getId());
            AssignmentPlan fresh = decideOne(payment, bill, excluded, new HashMap<>(), vendorCache);
            if (!fresh.willAssign()) {
                done.add(fresh);
                continue;
            }
            Commission match = coveringCommission(payment, bill, excluded, vendorCache).orElseThrow();
            Optional<String> overLimit = apply(payment, match, actor, vendorCache);
            if (overLimit.isPresent()) {
                done.add(plan(payment, bill, false, match, overLimit.get()));
                continue;
            }
            done.add(fresh);
        }
        return done;
    }

    /** The assigned vendor's best live commission that covers this bill and amount. */
    @Transactional(readOnly = true)
    public Optional<BigDecimal> currentPercent(BillPayment payment, Bill bill) {
        if (!payment.isWithVendor() || payment.getBillAmount() == null) {
            return Optional.empty();
        }
        return commissionService.liveRates(bill.getCategoryId(), operatorId(bill)).stream()
                .filter(option -> option.getVendorId().equals(payment.getBillAssignedToId()))
                .filter(option -> option.covers(payment.getBillAmount()))
                .map(Commission::getCommission)
                .max(Comparator.naturalOrder());
    }

    private List<AssignmentPlan> decide(List<UUID> paymentIds) {
        if (paymentIds == null || paymentIds.isEmpty()) {
            throw new BadRequestException("Choose at least one bill");
        }
        LinkedHashSet<UUID> uniqueIds = new LinkedHashSet<>(paymentIds);
        BatchContext ctx = loadBatchContext(uniqueIds, true);
        Map<String, BigDecimal> pending = new HashMap<>();
        Map<String, Client> vendorCache = new HashMap<>();
        List<AssignmentPlan> plans = new ArrayList<>();
        for (UUID id : uniqueIds) {
            BillPayment payment = ctx.payment(id);
            Bill bill = ctx.bill(payment.getBillId());
            plans.add(decideOne(payment, bill, ctx.excludedFor(payment.getId()), pending, vendorCache));
        }
        return plans;
    }

    private AssignmentPlan decideOne(
            BillPayment payment,
            Bill bill,
            Set<String> excludedVendors,
            Map<String, BigDecimal> pending,
            Map<String, Client> vendorCache) {
        String blocked = blockReason(payment);
        if (blocked != null) {
            return plan(payment, bill, false, null, blocked);
        }
        return coveringCommission(payment, bill, excludedVendors, vendorCache)
                .map(match -> {
                    String overLimit = dailyLimitService.blockReason(
                            match.getVendorId(), match.getVendorName(), payment.getBillAmount(),
                            pending.getOrDefault(match.getVendorId(), BigDecimal.ZERO)).orElse(null);
                    if (overLimit != null) {
                        return plan(payment, bill, false, match, overLimit);
                    }
                    pending.merge(match.getVendorId(), payment.getBillAmount(), BigDecimal::add);
                    return plan(payment, bill, true, match, null);
                })
                .orElseGet(() -> plan(payment, bill, false, null, uncoveredReason(payment, bill, excludedVendors, vendorCache)));
    }

    private String blockReason(BillPayment payment) {
        if (payment.isWithVendor()) {
            return "Already assigned to " + payment.getBillAssignedToName();
        }
        if (payment.getOrgStatus() == BillPayment.OrgStatus.PAID) {
            return "Already settled";
        }
        if (payment.getOrgStatus() == BillPayment.OrgStatus.IN_PROCESS) {
            return "Paytrix has already picked this bill up";
        }
        if (payment.getBillAmount() == null) {
            return "This bill has no amount";
        }
        return null;
    }

    private String uncoveredReason(
            BillPayment payment, Bill bill, Set<String> excluded, Map<String, Client> vendorCache) {
        List<Commission> covering = commissionService.liveRates(bill.getCategoryId(), operatorId(bill)).stream()
                .filter(option -> option.covers(payment.getBillAmount()))
                .filter(option -> vendorIsActive(option, vendorCache))
                .toList();
        if (!covering.isEmpty() && covering.stream().allMatch(option -> excluded.contains(option.getVendorId()))) {
            return "The vendor for this amount already sent the bill back";
        }
        return "No commission rule covers this amount";
    }

    private Optional<Commission> coveringCommission(
            BillPayment payment, Bill bill, Set<String> excludedVendorIds, Map<String, Client> vendorCache) {
        Set<String> excluded = excludedVendorIds == null ? Set.of() : excludedVendorIds;
        return commissionService.liveRates(bill.getCategoryId(), operatorId(bill)).stream()
                .filter(option -> !excluded.contains(option.getVendorId()))
                .filter(option -> option.covers(payment.getBillAmount()))
                .filter(option -> vendorIsActive(option, vendorCache))
                .max(Comparator.comparing(Commission::getCommission)
                        .thenComparing(Commission::getCreatedAt, Comparator.reverseOrder()));
    }

    /** Empty when the bill was assigned. A present reason means it stayed with Paytrix. */
    private Optional<String> apply(
            BillPayment payment, Commission match, String actor, Map<String, Client> vendorCache) {
        Optional<String> overLimit = dailyLimitService.consume(
                match.getVendorId(), payment.getId(), payment.getBillAmount());
        if (overLimit.isPresent()) {
            return overLimit;
        }
        Client vendor = vendorCache.computeIfAbsent(
                match.getVendorId(), id -> clientService.find(id).orElse(null));
        if (vendor == null) {
            vendor = clientService.getById(match.getVendorId());
        }
        Instant now = Instant.now();
        if (billPaymentRepository.assignPayment(
                payment.getId(), BillPayment.AssignedTo.VENDOR, vendor.getId(), vendor.getClientName(), now) == 0) {
            return Optional.of("Already settled");
        }
        payment.assignToVendor(vendor.getId(), vendor.getClientName(), now);
        activityLogService.log(payment.getBillId(), payment.getId(), BillPaymentLog.EventType.ASSIGNED,
                "Assigned to " + vendor.getClientName() + " at " + percentText(match.getCommission()) + ".", actor);
        MoneyActionLog.record("assign", actor, payment.getId().toString());
        return Optional.empty();
    }

    private AssignmentPlan plan(BillPayment payment, Bill bill, boolean willAssign, Commission match, String reason) {
        String biller = bill.getBillerName() == null || bill.getBillerName().isBlank()
                ? bill.getOperatorName() : bill.getBillerName();
        return new AssignmentPlan(
                payment.getId(),
                biller,
                bill.getCustomerBillAccountNumber(),
                payment.getBillAmount(),
                payment.getCorpName(),
                willAssign,
                match == null ? null : match.getVendorId(),
                match == null ? null : match.getVendorName(),
                match == null ? null : match.getCommission(),
                reason);
    }

    private BatchContext loadBatchContext(Collection<UUID> paymentIds, boolean loadRejections) {
        Map<UUID, BillPayment> paymentsById = billPaymentRepository.findAllById(paymentIds).stream()
                .collect(Collectors.toMap(BillPayment::getId, Function.identity(), (left, right) -> left));
        Set<String> billIds = paymentsById.values().stream()
                .map(BillPayment::getBillId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, Bill> billsById = billIds.isEmpty()
                ? Map.of()
                : billRepository.findAllById(billIds).stream()
                        .collect(Collectors.toMap(Bill::getId, Function.identity(), (left, right) -> left));
        Map<UUID, Set<String>> excludedByPayment = new HashMap<>();
        if (loadRejections && !paymentsById.isEmpty()) {
            for (BillPaymentRejection r : rejectionRepository.findByBillPaymentIdIn(paymentsById.keySet())) {
                excludedByPayment.computeIfAbsent(r.getBillPaymentId(), k -> new HashSet<>())
                        .add(r.getVendorClientId());
            }
        }
        return new BatchContext(paymentsById, billsById, excludedByPayment);
    }

    private record BatchContext(
            Map<UUID, BillPayment> paymentsById,
            Map<String, Bill> billsById,
            Map<UUID, Set<String>> excludedByPayment) {
        BillPayment payment(UUID id) {
            BillPayment payment = paymentsById.get(id);
            if (payment == null) {
                throw new ResourceNotFoundException("Bill payment not found");
            }
            return payment;
        }

        Bill bill(String billId) {
            Bill bill = billId == null ? null : billsById.get(billId);
            if (bill == null) {
                throw new ResourceNotFoundException("Bill not found");
            }
            return bill;
        }

        Set<String> excludedFor(UUID paymentId) {
            return excludedByPayment.getOrDefault(paymentId, Set.of());
        }
    }

    private String operatorId(Bill bill) {
        if (bill.getOperatorId() != null) {
            return bill.getOperatorId();
        }
        return operatorRepository.findActiveByCategory(bill.getCategoryId()).stream()
                .filter(operator -> bill.getOperatorName().equals(operator.operatorName()))
                .map(operator -> operator.operatorId())
                .findFirst()
                .orElse(null);
    }

    private boolean vendorIsActive(Commission rate, Map<String, Client> vendorCache) {
        String vid = rate.getVendorId();
        if (!vendorCache.containsKey(vid)) {
            vendorCache.put(vid, clientService.find(vid).orElse(null));
        }
        Client client = vendorCache.get(vid);
        return client != null
                && client.getClientType() == Client.ClientType.VENDOR
                && client.getStatus() == Client.ClientStatus.ACTIVE;
    }

    private static String percentText(BigDecimal percent) {
        return percent.stripTrailingZeros().toPlainString() + "%";
    }

    public record AssignmentPlan(
            UUID billPaymentId,
            String billerName,
            String consumerNumber,
            BigDecimal amount,
            String corporateName,
            boolean willAssign,
            String vendorId,
            String vendorName,
            BigDecimal commissionPercent,
            String reason) {
    }
}
