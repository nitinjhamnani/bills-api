package com.b2bfintech.app.service;

import com.b2bfintech.app.config.BillingCatalogProperties;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.spi.bbps.BbpsProvider;
import com.b2bfintech.platform.model.BbpsCategory;
import com.b2bfintech.platform.model.CategoryOperator;
import com.b2bfintech.platform.repository.BbpsCategoryRepository;
import com.b2bfintech.platform.repository.CategoryOperatorRepository;
import com.b2bfintech.platform.service.CatalogCache;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bill creation reads operators and their fields from memory, then the database, and calls the
 * provider only when both are empty. Once a non-empty field list is fetched, it is persisted in
 * PostgreSQL ({@code category_operators.operator_params}) and cached in {@link CatalogCache}.
 */
@Service
public class BbpsLookupService {

    private static final Logger log = LoggerFactory.getLogger(BbpsLookupService.class);

    private static final TypeReference<List<BbpsProvider.ProviderBillerParameter>> PARAMETERS =
            new TypeReference<>() {
            };

    private final ObjectProvider<BbpsProvider> providers;
    private final BbpsCategoryRepository categoryRepository;
    private final CategoryOperatorRepository operatorRepository;
    private final CatalogCache catalogCache;
    private final BillingCatalogProperties catalogProperties;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();

    public BbpsLookupService(
            ObjectProvider<BbpsProvider> providers,
            BbpsCategoryRepository categoryRepository,
            CategoryOperatorRepository operatorRepository,
            CatalogCache catalogCache,
            BillingCatalogProperties catalogProperties,
            ObjectMapper objectMapper) {
        this.providers = providers;
        this.categoryRepository = categoryRepository;
        this.operatorRepository = operatorRepository;
        this.catalogCache = catalogCache;
        this.catalogProperties = catalogProperties;
        this.objectMapper = objectMapper;
    }

    public List<BbpsProvider.ProviderBiller> billers(String categoryId) {
        List<BbpsProvider.ProviderBiller> cached = catalogCache.operators(categoryId);
        if (cached != null) {
            return cached;
        }
        synchronized (lock("operators:" + categoryId)) {
            cached = catalogCache.operators(categoryId);
            if (cached != null) {
                return cached;
            }
            BbpsCategory category = requireCategory(categoryId);
            if (operatorRepository.existsByCategoryId(category.id())) {
                return remember(categoryId, offered(operatorRepository.findActiveByCategory(category.id())));
            }
            List<BbpsProvider.ProviderBiller> fetched = offeredBillers(provider().fetchBillers(categoryId));
            if (fetched.isEmpty()) {
                return fetched;
            }
            try {
                operatorRepository.insertAll(category.id(), category.providerCode(), fetched);
            } catch (DataIntegrityViolationException ex) {
                return remember(categoryId, offered(operatorRepository.findActiveByCategory(category.id())));
            }
            catalogCache.putOperators(categoryId, fetched);
            return fetched;
        }
    }

    public List<BbpsProvider.ProviderBillerParameter> parameters(String categoryId, String billerId) {
        if (catalogProperties.excludes(billerId)) {
            throw new BadRequestException("Unknown biller for this category");
        }
        if (catalogCache.hasParameters(billerId)) {
            List<BbpsProvider.ProviderBillerParameter> cached = catalogCache.parameters(billerId);
            if (!cached.isEmpty()) {
                return cached;
            }
        }
        synchronized (lock("params:" + billerId)) {
            if (catalogCache.hasParameters(billerId)) {
                List<BbpsProvider.ProviderBillerParameter> cached = catalogCache.parameters(billerId);
                if (!cached.isEmpty()) {
                    return cached;
                }
            }
            CategoryOperator stored = operatorRepository.findActiveByOperatorId(billerId).orElse(null);
            if (stored != null && stored.operatorParams() != null && !stored.operatorParams().isBlank()) {
                List<BbpsProvider.ProviderBillerParameter> parameters = readParametersSafely(billerId, stored.operatorParams());
                if (!parameters.isEmpty()) {
                    catalogCache.putParameters(billerId, parameters);
                    return parameters;
                }
            }
            BbpsCategory category = requireCategory(categoryId);
            if (stored == null && !operatorRepository.existsByCategoryId(category.id())) {
                billers(categoryId);
                stored = operatorRepository.findActiveByOperatorId(billerId).orElse(null);
            }
            List<BbpsProvider.ProviderBillerParameter> fetched =
                    List.copyOf(provider().fetchBillerParameters(categoryId, billerId));
            if (!fetched.isEmpty()) {
                if (stored != null) {
                    try {
                        operatorRepository.saveParams(billerId, writeParameters(fetched));
                    } catch (RuntimeException ex) {
                        log.error("Failed to persist operator parameters for {} in DB; caching in memory", billerId, ex);
                    }
                }
                catalogCache.putParameters(billerId, fetched);
            }
            return fetched;
        }
    }

    private List<CategoryOperator> offered(List<CategoryOperator> stored) {
        return stored.stream()
                .filter(operator -> !catalogProperties.excludes(operator.operatorId()))
                .toList();
    }

    private List<BbpsProvider.ProviderBiller> offeredBillers(List<BbpsProvider.ProviderBiller> fetched) {
        return fetched.stream()
                .filter(biller -> !catalogProperties.excludes(biller.billerId()))
                .toList();
    }

    private List<BbpsProvider.ProviderBiller> remember(String categoryId, List<CategoryOperator> stored) {
        rememberParameters(stored);
        List<BbpsProvider.ProviderBiller> operators = stored.stream()
                .map(operator -> toBiller(operator, categoryId))
                .toList();
        catalogCache.putOperators(categoryId, operators);
        return operators;
    }

    private void rememberParameters(List<CategoryOperator> stored) {
        for (CategoryOperator operator : stored) {
            if (operator.operatorParams() != null
                    && !operator.operatorParams().isBlank()
                    && !catalogCache.hasParameters(operator.operatorId())) {
                List<BbpsProvider.ProviderBillerParameter> parsed =
                        readParametersSafely(operator.operatorId(), operator.operatorParams());
                if (!parsed.isEmpty()) {
                    catalogCache.putParameters(operator.operatorId(), parsed);
                }
            }
        }
    }

    private BbpsProvider.ProviderBiller toBiller(CategoryOperator operator, String categoryId) {
        return new BbpsProvider.ProviderBiller(operator.operatorId(), operator.operatorName(), categoryId, operator.active());
    }

    private BbpsCategory requireCategory(String categoryId) {
        return catalogCache.category(categoryId)
                .or(() -> categoryRepository.findActiveByCategoryId(categoryId))
                .orElseThrow(() -> new BadRequestException("Unknown category: " + categoryId));
    }

    private String writeParameters(List<BbpsProvider.ProviderBillerParameter> parameters) {
        try {
            return objectMapper.writeValueAsString(parameters);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not store operator parameters", ex);
        }
    }

    private List<BbpsProvider.ProviderBillerParameter> readParametersSafely(String operatorId, String json) {
        try {
            return objectMapper.readValue(json, PARAMETERS);
        } catch (JsonProcessingException ex) {
            log.warn("Corrupt stored operator_params JSON for {}; will re-fetch from provider", operatorId, ex);
            return List.of();
        }
    }

    private Object lock(String key) {
        return locks.computeIfAbsent(key, ignored -> new Object());
    }

    private BbpsProvider provider() {
        BbpsProvider provider = providers.getIfAvailable();
        if (provider == null) {
            throw new BadRequestException("Bill provider is not configured");
        }
        return provider;
    }
}
