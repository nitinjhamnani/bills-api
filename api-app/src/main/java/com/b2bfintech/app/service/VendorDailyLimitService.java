package com.b2bfintech.app.service;

import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.entity.VendorAssignmentUsage;
import com.b2bfintech.organisation.entity.VendorDetails;
import com.b2bfintech.organisation.repository.VendorAssignmentUsageRepository;
import com.b2bfintech.organisation.repository.VendorDetailsRepository;
import com.b2bfintech.organisation.service.ClientService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** A vendor's rupee cap for bills assigned between midnight and the next midnight in India. */
@Service
public class VendorDailyLimitService {

    static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private final VendorDetailsRepository vendors;
    private final VendorAssignmentUsageRepository usage;
    private final ClientService clientService;

    public VendorDailyLimitService(
            VendorDetailsRepository vendors,
            VendorAssignmentUsageRepository usage,
            ClientService clientService) {
        this.vendors = vendors;
        this.usage = usage;
        this.clientService = clientService;
    }

    /** The cap only. Today's usage is filled in by {@link #snapshot(String)}. */
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> limits() {
        Map<String, BigDecimal> limits = new HashMap<>();
        for (VendorDetails vendor : vendors.findAll()) {
            limits.put(vendor.getVendorId(), vendor.getDailyAssignmentLimit());
        }
        return limits;
    }

    @Transactional(readOnly = true)
    public Snapshot snapshot(String vendorId) {
        VendorDetails vendor = requireVendor(vendorId);
        BigDecimal used = usedToday(vendorId);
        BigDecimal limit = vendor.getDailyAssignmentLimit();
        BigDecimal remaining = limit == null ? null : limit.subtract(used).max(BigDecimal.ZERO);
        return new Snapshot(limit, used, remaining);
    }

    /** {@code amount} null removes the cap. */
    @Transactional
    public void setLimit(String vendorId, BigDecimal amount) {
        VendorDetails vendor = requireVendor(vendorId);
        if (amount == null) {
            vendor.setDailyAssignmentLimit(null);
        } else {
            if (amount.signum() < 0) {
                throw new BadRequestException("Daily limit cannot be negative");
            }
            if (amount.stripTrailingZeros().scale() > 2) {
                throw new BadRequestException("Daily limit can have at most 2 decimal places");
            }
            vendor.setDailyAssignmentLimit(amount.setScale(2, RoundingMode.UNNECESSARY));
        }
        vendors.save(vendor);
    }

    /**
     * Why this bill cannot be assigned, including amounts already reserved earlier in the same batch.
     * Empty when the vendor has no cap or the whole bill still fits.
     */
    @Transactional(readOnly = true)
    public Optional<String> blockReason(String vendorId, String vendorName, BigDecimal amount, BigDecimal pending) {
        VendorDetails vendor = vendors.findById(vendorId).orElse(null);
        if (vendor == null || vendor.getDailyAssignmentLimit() == null || amount == null || amount.signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal already = usedToday(vendorId).add(pending == null ? BigDecimal.ZERO : pending);
        return overLimit(vendorName, vendor.getDailyAssignmentLimit(), already, amount);
    }

    /**
     * Records the bill against today's cap. Empty when the assignment may proceed.
     * A bill that does not fit is not recorded.
     */
    @Transactional
    public Optional<String> consume(String vendorId, UUID billPaymentId, BigDecimal amount) {
        VendorDetails vendor = vendors.lockById(vendorId)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor not found"));
        if (amount == null || amount.signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal limit = vendor.getDailyAssignmentLimit();
        BigDecimal used = usedToday(vendorId);
        if (limit != null) {
            Optional<String> blocked = overLimit(vendor.getName(), limit, used, amount);
            if (blocked.isPresent()) {
                return blocked;
            }
        }
        VendorAssignmentUsage row = new VendorAssignmentUsage();
        row.setVendorId(vendorId);
        row.setBillPaymentId(billPaymentId);
        row.setAmount(amount.setScale(2, RoundingMode.HALF_UP));
        row.setAssignedAt(Instant.now());
        usage.saveAndFlush(row);
        return Optional.empty();
    }

    private VendorDetails requireVendor(String vendorId) {
        Client client = clientService.getById(vendorId);
        if (client.getClientType() != Client.ClientType.VENDOR) {
            throw new BadRequestException("A daily limit is only for a vendor");
        }
        return vendors.findById(vendorId)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor not found"));
    }

    private BigDecimal usedToday(String vendorId) {
        LocalDate today = LocalDate.now(INDIA);
        Instant from = today.atStartOfDay(INDIA).toInstant();
        Instant to = today.plusDays(1).atStartOfDay(INDIA).toInstant();
        BigDecimal sum = usage.sumAmount(vendorId, from, to);
        return sum == null ? BigDecimal.ZERO : sum;
    }

    private static Optional<String> overLimit(String vendorName, BigDecimal limit, BigDecimal used, BigDecimal amount) {
        if (used.add(amount).compareTo(limit) <= 0) {
            return Optional.empty();
        }
        BigDecimal remaining = limit.subtract(used).max(BigDecimal.ZERO);
        String name = vendorName == null || vendorName.isBlank() ? "This vendor" : vendorName;
        return Optional.of(name + " has " + rupee(remaining) + " left of today's " + rupee(limit)
                + " limit. This bill is " + rupee(amount) + ".");
    }

    private static String rupee(BigDecimal amount) {
        return "₹" + amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    public record Snapshot(BigDecimal limit, BigDecimal usedToday, BigDecimal remaining) {
        public static Snapshot none() {
            return new Snapshot(null, null, null);
        }
    }
}
