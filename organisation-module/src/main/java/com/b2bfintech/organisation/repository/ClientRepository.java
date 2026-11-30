package com.b2bfintech.organisation.repository;

import com.b2bfintech.organisation.entity.Client;
import com.b2bfintech.organisation.entity.CorpDetails;
import com.b2bfintech.organisation.entity.VendorDetails;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Loads a corporate or a vendor as the client the rest of the application already uses. */
@Repository
public class ClientRepository {

    private final CorpDetailsRepository corps;
    private final VendorDetailsRepository vendors;

    public ClientRepository(CorpDetailsRepository corps, VendorDetailsRepository vendors) {
        this.corps = corps;
        this.vendors = vendors;
    }

    public Optional<Client> findById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        if (id.startsWith("VD")) {
            return vendors.findById(id).map(ClientRecords::fromVendor)
                    .or(() -> corps.findById(id).map(ClientRecords::fromCorp));
        }
        return corps.findById(id).map(ClientRecords::fromCorp)
                .or(() -> vendors.findById(id).map(ClientRecords::fromVendor));
    }

    public Optional<Client.ClientStatus> findAccountStatusById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        if (id.startsWith("VD")) {
            return vendors.findAccountStatusById(id)
                    .or(() -> corps.findAccountStatusById(id));
        }
        return corps.findAccountStatusById(id)
                .or(() -> vendors.findAccountStatusById(id));
    }

    public List<Client> findAllById(Collection<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Set<String> corpIds = new LinkedHashSet<>();
        Set<String> vendorIds = new LinkedHashSet<>();
        for (String id : ids) {
            if (id == null || id.isBlank()) {
                continue;
            }
            if (id.startsWith("VD")) {
                vendorIds.add(id);
            } else {
                corpIds.add(id);
            }
        }
        List<Client> result = new ArrayList<>();
        Set<String> foundIds = new HashSet<>();
        if (!corpIds.isEmpty()) {
            for (CorpDetails row : corps.findAllById(corpIds)) {
                result.add(ClientRecords.fromCorp(row));
                foundIds.add(row.getCorpId());
            }
        }
        if (!vendorIds.isEmpty()) {
            for (VendorDetails row : vendors.findAllById(vendorIds)) {
                result.add(ClientRecords.fromVendor(row));
                foundIds.add(row.getVendorId());
            }
        }
        Set<String> remainingForVendors = new LinkedHashSet<>(corpIds);
        remainingForVendors.removeAll(foundIds);
        remainingForVendors.removeIf(id -> id.startsWith("CO"));
        if (!remainingForVendors.isEmpty()) {
            for (VendorDetails row : vendors.findAllById(remainingForVendors)) {
                result.add(ClientRecords.fromVendor(row));
                foundIds.add(row.getVendorId());
            }
        }
        Set<String> remainingForCorps = new LinkedHashSet<>(vendorIds);
        remainingForCorps.removeAll(foundIds);
        if (!remainingForCorps.isEmpty()) {
            for (CorpDetails row : corps.findAllById(remainingForCorps)) {
                result.add(ClientRecords.fromCorp(row));
            }
        }
        return result;
    }

    public List<Client> findAll() {
        List<Client> all = new ArrayList<>();
        corps.findAll().forEach(row -> all.add(ClientRecords.fromCorp(row)));
        vendors.findAll().forEach(row -> all.add(ClientRecords.fromVendor(row)));
        all.sort(Comparator.comparing(client -> client.getClientName() == null ? "" : client.getClientName(),
                String.CASE_INSENSITIVE_ORDER));
        return all;
    }

    public List<Client> findAllCorporates() {
        return corps.findAllByOrderByNameAsc().stream()
                .map(ClientRecords::fromCorp)
                .toList();
    }

    public List<Client> findAllVendors() {
        return vendors.findAllByOrderByNameAsc().stream()
                .map(ClientRecords::fromVendor)
                .toList();
    }

    public List<Client> findSalesAssignedCorporates() {
        return corps.findAssignedToSales().stream()
                .map(ClientRecords::fromCorp)
                .toList();
    }

    public long countAll() {
        return corps.count() + vendors.count();
    }

    public int updateAccountStatus(String id, Client.ClientType clientType, Client.ClientStatus status) {
        boolean active = status == Client.ClientStatus.ACTIVE;
        if (clientType == Client.ClientType.VENDOR) {
            return vendors.updateAccountStatus(id, status, active);
        }
        return corps.updateAccountStatus(id, status, active);
    }

    public int updateSalesAssignment(String corpId, String salesUserId) {
        if (salesUserId == null || salesUserId.isBlank()) {
            return corps.updateSalesAssignment(corpId, null, null);
        }
        return corps.updateSalesAssignment(corpId, CorpDetails.OnboardedBy.ORG_SALES, salesUserId);
    }

    public void replaceSalesAssignments(String salesUserId, Collection<String> corpIds) {
        if (corpIds == null || corpIds.isEmpty()) {
            corps.clearAllForSalesPerson(salesUserId);
            return;
        }
        corps.clearSalesPersonNotIn(salesUserId, corpIds);
        corps.assignSalesPersonIn(corpIds, salesUserId);
    }

    public int markKycComplete(String id, Client.ClientType clientType) {
        if (clientType == Client.ClientType.VENDOR) {
            return vendors.markKycComplete(id);
        }
        return corps.markKycComplete(id);
    }

    public int markContractSigned(String id, Client.ClientType clientType) {
        if (clientType == Client.ClientType.VENDOR) {
            return vendors.markContractSigned(id);
        }
        return corps.markContractSigned(id);
    }

    public Client save(Client client) {
        if (client.getClientType() == Client.ClientType.VENDOR) {
            VendorDetails row = vendors.findById(client.getId()).orElseGet(VendorDetails::new);
            ClientRecords.copyToVendor(client, row);
            vendors.save(row);
            return ClientRecords.fromVendor(row);
        }
        CorpDetails row = corps.findById(client.getId()).orElseGet(CorpDetails::new);
        ClientRecords.copyToCorp(client, row);
        corps.save(row);
        return ClientRecords.fromCorp(row);
    }

    public boolean existsByClientCode(String code) {
        if (code == null || code.isBlank()) {
            return false;
        }
        if (code.startsWith("VD")) {
            return vendors.existsById(code) || corps.existsById(code);
        }
        return corps.existsById(code) || vendors.existsById(code);
    }

    public boolean existsBySalesUserId(String salesUserId) {
        return salesUserId != null && corps.existsByOnboardedByAndOnboardedById(
                CorpDetails.OnboardedBy.ORG_SALES, salesUserId);
    }

    public List<Client> findBySalesUserIdOrderByClientNameAsc(String salesUserId) {
        return corps.findByOnboardedByAndOnboardedByIdOrderByNameAsc(
                CorpDetails.OnboardedBy.ORG_SALES, salesUserId).stream()
                .map(ClientRecords::fromCorp)
                .toList();
    }
}
