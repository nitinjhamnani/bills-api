package com.b2bfintech.app.controller;

import com.b2bfintech.app.service.BbpsLookupService;
import com.b2bfintech.common.exception.BadRequestException;
import com.b2bfintech.common.security.AuthenticatedUser;
import com.b2bfintech.common.spi.bbps.BbpsProvider;
import com.b2bfintech.organisation.entity.Cashback;
import com.b2bfintech.organisation.service.CashbackService;
import com.b2bfintech.organisation.service.CategoryEnablementService;
import com.b2bfintech.platform.model.BbpsCategory;
import com.b2bfintech.platform.repository.BbpsCategoryRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/paytrix/cashbacks")
@PreAuthorize("hasRole('ORGANISATION_ADMIN')")
public class CashbackController {

    private final CashbackService cashbackService;
    private final BbpsCategoryRepository categoryRepository;
    private final CategoryEnablementService categoryEnablementService;
    private final BbpsLookupService lookupService;

    public CashbackController(
            CashbackService cashbackService, BbpsCategoryRepository categoryRepository,
            CategoryEnablementService categoryEnablementService, BbpsLookupService lookupService) {
        this.cashbackService = cashbackService;
        this.categoryRepository = categoryRepository;
        this.categoryEnablementService = categoryEnablementService;
        this.lookupService = lookupService;
    }

    @GetMapping
    public List<CashbackDto> list(@RequestParam String corporateId) {
        return toDtos(cashbackService.list(corporateId));
    }

    @PostMapping
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    public CreateManyResult create(@Valid @RequestBody CreateRequest request, @AuthenticationPrincipal AuthenticatedUser principal) {
        BbpsCategory category = requireEnabled(request.categoryId().trim());
        List<String> operatorIds = request.operatorIds() == null
                ? List.of()
                : request.operatorIds().stream()
                        .filter(id -> id != null && !id.isBlank())
                        .map(String::trim)
                        .collect(Collectors.toCollection(LinkedHashSet::new))
                        .stream()
                        .toList();
        if (operatorIds.isEmpty()) {
            throw new BadRequestException("Select at least one operator");
        }
        Map<String, BbpsProvider.ProviderBiller> operators = lookupService.billers(category.categoryId()).stream()
                .collect(Collectors.toMap(BbpsProvider.ProviderBiller::billerId, Function.identity(), (left, right) -> left));
        List<Cashback> created = new ArrayList<>();
        List<SkippedOperator> skipped = new ArrayList<>();
        CashbackService.Actor actor = actor(principal);
        for (String operatorId : operatorIds) {
            BbpsProvider.ProviderBiller operator = operators.get(operatorId);
            if (operator == null) {
                skipped.add(new SkippedOperator(operatorId, operatorId, "Operator not found for this category"));
                continue;
            }
            try {
                created.add(cashbackService.create(new CashbackService.NewCashback(
                        category.id(), operator.billerId(), operator.name(), request.corporateId().trim(),
                        request.corporateCashback(), request.agentSplit(), request.agentCashback()), actor));
            } catch (BadRequestException ex) {
                String message = ex.getMessage();
                skipped.add(new SkippedOperator(
                        operator.billerId(),
                        operator.name(),
                        message == null || message.isBlank() ? "This reward rule could not be created" : message));
            }
        }
        return new CreateManyResult(toDtos(created), skipped);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    public CashbackDto update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest request,
                              @AuthenticationPrincipal AuthenticatedUser principal) {
        Cashback saved = cashbackService.update(
                id, request.corporateCashback(), request.agentSplit(), request.agentCashback(), actor(principal));
        return toDtos(List.of(saved)).get(0);
    }

    @PatchMapping("/{id}/active")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    public CashbackDto setActive(@PathVariable UUID id, @Valid @RequestBody ActiveRequest request,
                                 @AuthenticationPrincipal AuthenticatedUser principal) {
        return toDtos(List.of(cashbackService.setActive(id, request.active(), actor(principal)))).get(0);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ORGANISATION_ADMIN')")
    public void delete(@PathVariable UUID id, @AuthenticationPrincipal AuthenticatedUser principal) {
        cashbackService.delete(id, actor(principal));
    }

    private BbpsCategory requireEnabled(String categoryId) {
        BbpsCategory category = categoryRepository.findActiveByCategoryId(categoryId)
                .orElseThrow(() -> new BadRequestException("Unknown category: " + categoryId));
        if (!categoryEnablementService.isOrganisationEnabled(category.categoryId())) {
            throw new BadRequestException("Category '" + category.categoryId() + "' is not enabled for Paytrix");
        }
        return category;
    }

    private List<CashbackDto> toDtos(List<Cashback> rows) {
        Map<UUID, BbpsCategory> categories = categoryRepository.findAllActive().stream()
                .collect(Collectors.toMap(BbpsCategory::id, Function.identity(), (left, right) -> left));
        return rows.stream().map(row -> {
            BbpsCategory category = categories.get(row.getCategoryId());
            return new CashbackDto(
                    row.getId(), row.getCategoryId(),
                    category == null ? null : category.categoryId(),
                    category == null ? "Unknown category" : category.name(),
                    row.getOperatorId(), row.getOperatorName(),
                    row.getCorporateId(), row.getCorporateName(),
                    row.isAgentSplit(), row.getAgentName(), row.getAgentNickname(),
                    row.getCorporateCashback(), row.getAgentCashback(), row.getTotalCashback(),
                    row.getStatus().name(), row.isActive(), row.getCreatedAt(), row.getUpdatedAt());
        }).toList();
    }

    private static CashbackService.Actor actor(AuthenticatedUser principal) {
        String name = principal.displayName();
        if (name == null || name.isBlank()) {
            name = principal.userId();
        }
        return new CashbackService.Actor(principal.userId(), name);
    }

    public record CreateRequest(
            @NotBlank String categoryId,
            @NotNull List<@NotBlank String> operatorIds,
            @NotBlank String corporateId,
            @NotNull @DecimalMin("0.001") @DecimalMax("100") BigDecimal corporateCashback,
            boolean agentSplit,
            @DecimalMin("0.001") @DecimalMax("100") BigDecimal agentCashback) {
    }

    public record SkippedOperator(String operatorId, String operatorName, String message) {
    }

    public record CreateManyResult(List<CashbackDto> created, List<SkippedOperator> skipped) {
    }

    public record UpdateRequest(
            @NotNull @DecimalMin("0.001") @DecimalMax("100") BigDecimal corporateCashback,
            boolean agentSplit,
            @DecimalMin("0.001") @DecimalMax("100") BigDecimal agentCashback) {
    }

    public record ActiveRequest(@NotNull Boolean active) {
    }

    public record CashbackDto(
            UUID id, UUID categoryId, String categoryCode, String categoryName,
            String operatorId, String operatorName, String corporateId, String corporateName,
            boolean agentSplit, String agentName, String agentNickname,
            BigDecimal corporateCashback, BigDecimal agentCashback, BigDecimal cashback,
            String status, boolean isActive, Instant createdAt, Instant updatedAt) {
    }
}
