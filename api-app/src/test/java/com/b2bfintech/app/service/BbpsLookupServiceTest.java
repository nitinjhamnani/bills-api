package com.b2bfintech.app.service;

import com.b2bfintech.app.config.BillingCatalogProperties;
import com.b2bfintech.common.spi.bbps.BbpsProvider;
import com.b2bfintech.platform.model.BbpsCategory;
import com.b2bfintech.platform.model.CategoryOperator;
import com.b2bfintech.platform.repository.BbpsCategoryRepository;
import com.b2bfintech.platform.repository.CategoryOperatorRepository;
import com.b2bfintech.platform.service.CatalogCache;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BbpsLookupServiceTest {

    private static final UUID CATEGORY_ROW = UUID.randomUUID();

    private BbpsProvider provider;
    private CategoryOperatorRepository operatorRepository;
    private CatalogCache catalogCache;
    private BbpsLookupService service;

    @BeforeEach
    void setUp() {
        provider = mock(BbpsProvider.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<BbpsProvider> providers = mock(ObjectProvider.class);
        when(providers.getIfAvailable()).thenReturn(provider);

        BbpsCategoryRepository categoryRepository = mock(BbpsCategoryRepository.class);
        operatorRepository = mock(CategoryOperatorRepository.class);
        when(categoryRepository.findActiveByCategoryId("Mobile Postpaid")).thenReturn(Optional.of(
                new BbpsCategory(CATEGORY_ROW, "BRANCHX", "Mobile Postpaid", "Mobile Postpaid", "fetch", true, Instant.now())));
        when(categoryRepository.findActiveByCategoryId("Electricity")).thenReturn(Optional.of(
                new BbpsCategory(CATEGORY_ROW, "BRANCHX", "Electricity", "Electricity", "fetch", true, Instant.now())));

        BillingCatalogProperties properties = new BillingCatalogProperties();
        properties.setExcludedOperatorIds(List.of("ATPOST000NAT01"));

        catalogCache = new CatalogCache(3_600_000);
        service = new BbpsLookupService(
                providers, categoryRepository, operatorRepository, catalogCache, properties, new ObjectMapper());
    }

    @Test
    void excludedOperatorIsNotSavedOnFirstLoad() {
        when(operatorRepository.existsByCategoryId(CATEGORY_ROW)).thenReturn(false);
        when(provider.fetchBillers("Mobile Postpaid")).thenReturn(List.of(
                new BbpsProvider.ProviderBiller("ATPOST000NAT01", "Airtel Postpaid", "Mobile Postpaid", true),
                new BbpsProvider.ProviderBiller("ATPOST000NAT02", "Airtel Postpaid (Fetch and Pay)", "Mobile Postpaid", true)));

        List<BbpsProvider.ProviderBiller> loaded = service.billers("Mobile Postpaid");

        assertEquals(List.of("ATPOST000NAT02"), loaded.stream().map(BbpsProvider.ProviderBiller::billerId).toList());
        verify(operatorRepository).insertAll(eq(CATEGORY_ROW), eq("BRANCHX"), eq(List.of(
                new BbpsProvider.ProviderBiller("ATPOST000NAT02", "Airtel Postpaid (Fetch and Pay)", "Mobile Postpaid", true))));
    }

    @Test
    void excludedOperatorAlreadyStoredIsNotLoaded() {
        when(operatorRepository.existsByCategoryId(CATEGORY_ROW)).thenReturn(true);
        when(operatorRepository.findActiveByCategory(CATEGORY_ROW)).thenReturn(List.of(
                operator("ATPOST000NAT01", "Airtel Postpaid"),
                operator("ATPOST000NAT02", "Airtel Postpaid (Fetch and Pay)")));

        List<BbpsProvider.ProviderBiller> loaded = service.billers("Mobile Postpaid");

        assertEquals(List.of("ATPOST000NAT02"), loaded.stream().map(BbpsProvider.ProviderBiller::billerId).toList());
        verify(provider, never()).fetchBillers(any());
        verify(operatorRepository, never()).insertAll(any(), any(), any());
    }

    @Test
    void parametersFetchFromProviderPersistToDbAndServeSubsequentReadsFromCache() {
        BbpsProvider.ProviderBillerParameter param = new BbpsProvider.ProviderBillerParameter(
                "Consumer ID", "Consumer ID", "NUMERIC", "^[0-9]{9}$", "Enter 9 characters", 0);
        when(operatorRepository.findActiveByOperatorId("WEST00000WBL75"))
                .thenReturn(Optional.of(operator("WEST00000WBL75", "West Bengal Electricity")));
        when(provider.fetchBillerParameters("Electricity", "WEST00000WBL75"))
                .thenReturn(List.of(param));

        List<BbpsProvider.ProviderBillerParameter> first = service.parameters("Electricity", "WEST00000WBL75");
        List<BbpsProvider.ProviderBillerParameter> second = service.parameters("Electricity", "WEST00000WBL75");

        assertEquals(List.of(param), first);
        assertEquals(List.of(param), second);
        assertTrue(catalogCache.hasParameters("WEST00000WBL75"));
        verify(provider, times(1)).fetchBillerParameters("Electricity", "WEST00000WBL75");
        verify(operatorRepository, times(1)).saveParams(eq("WEST00000WBL75"), any());
    }

    @Test
    void parametersStillCacheAndReturnEvenIfDbPersistenceFailsAndRefetchWhenStoredParamsAreEmptyJson() {
        BbpsProvider.ProviderBillerParameter param = new BbpsProvider.ProviderBillerParameter(
                "Consumer Number", "Consumer Number", "NUMERIC", "^[0-9]{12}$", "Enter 12 characters", 0);
        CategoryOperator emptyStored = new CategoryOperator(
                UUID.randomUUID(), "HPSEBL", "HPSEB0000HIP02", "BRANCHX", null, "[]", CATEGORY_ROW, true);
        when(operatorRepository.findActiveByOperatorId("HPSEB0000HIP02")).thenReturn(Optional.of(emptyStored));
        when(provider.fetchBillerParameters("Electricity", "HPSEB0000HIP02")).thenReturn(List.of(param));
        doThrow(new RuntimeException("transient DB error")).when(operatorRepository).saveParams(eq("HPSEB0000HIP02"), any());

        List<BbpsProvider.ProviderBillerParameter> result = service.parameters("Electricity", "HPSEB0000HIP02");

        assertEquals(List.of(param), result);
        assertTrue(catalogCache.hasParameters("HPSEB0000HIP02"));
    }

    private static CategoryOperator operator(String id, String name) {
        return new CategoryOperator(UUID.randomUUID(), name, id, "BRANCHX", null, null, CATEGORY_ROW, true);
    }
}
