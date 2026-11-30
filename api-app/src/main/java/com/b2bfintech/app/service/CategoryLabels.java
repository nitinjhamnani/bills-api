package com.b2bfintech.app.service;

import com.b2bfintech.platform.model.BbpsCategory;
import com.b2bfintech.platform.repository.BbpsCategoryRepository;
import com.b2bfintech.platform.service.CatalogCache;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Category id to display name, served from {@link CatalogCache} with DB fallback when cold. */
@Component
public class CategoryLabels {

    private final BbpsCategoryRepository categoryRepository;
    private final CatalogCache catalogCache;

    @Autowired
    public CategoryLabels(BbpsCategoryRepository categoryRepository, CatalogCache catalogCache) {
        this.categoryRepository = categoryRepository;
        this.catalogCache = catalogCache;
    }

    public CategoryLabels(BbpsCategoryRepository categoryRepository) {
        this(categoryRepository, null);
    }

    public Map<String, String> names() {
        if (catalogCache != null) {
            List<BbpsCategory> cached = catalogCache.categories();
            if (cached != null && !cached.isEmpty()) {
                Map<String, String> names = new LinkedHashMap<>();
                for (BbpsCategory cat : cached) {
                    names.put(cat.categoryId(), cat.name());
                }
                return names;
            }
        }
        return categoryRepository.namesById();
    }

    public Function<String, String> lookup() {
        Map<String, String> names = names();
        return code -> names.getOrDefault(code, code);
    }
}
