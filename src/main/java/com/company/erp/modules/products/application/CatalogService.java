package com.company.erp.modules.products.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.products.domain.ProductBrand;
import com.company.erp.modules.products.domain.ProductCategory;
import com.company.erp.modules.products.repository.ProductBrandRepository;
import com.company.erp.modules.products.repository.ProductCategoryRepository;
import com.company.erp.modules.products.repository.ProductRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;

/** Categories (tree) and brands of the internal catalog. ERP-owned: store imports never write them. */
@Service
public class CatalogService {

    public record CategoryView(UUID id, String name, UUID parentId, long version) {
    }

    public record BrandView(UUID id, String name, long version) {
    }

    private final ProductCategoryRepository categories;
    private final ProductBrandRepository brands;
    private final ProductRepository products;
    private final AccessControl access;
    private final AuditPublisher audit;

    public CatalogService(ProductCategoryRepository categories, ProductBrandRepository brands, ProductRepository products,
            AccessControl access, AuditPublisher audit) {
        this.categories = categories;
        this.brands = brands;
        this.products = products;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<CategoryView> categories() {
        access.require("product:read");
        return categories.findByCompanyIdOrderByNameAsc(access.requireCompanyId()).stream().map(CatalogService::view).toList();
    }

    @Transactional
    public CategoryView createCategory(String name, UUID parentId) {
        access.require("product:create");
        UUID companyId = access.requireCompanyId();
        requireFreeCategoryName(companyId, name, new UUID(0, 0));
        if (parentId != null) loadCategory(parentId);
        ProductCategory c = categories.saveAndFlush(new ProductCategory(companyId, name, parentId));
        audit.record("product_category.created", "product_category", c.getId(), "Created category " + c.getName(), Map.of());
        return view(c);
    }

    @Transactional
    public CategoryView updateCategory(UUID id, String name, UUID parentId, Long version) {
        access.require("product:update");
        ProductCategory c = loadCategory(id);
        checkVersion(version, c.getVersion());
        requireFreeCategoryName(c.getCompanyId(), name, c.getId());
        // the new parent must not be the category itself or one of its descendants (no cycles)
        for (UUID p = parentId; p != null; p = loadCategory(p).getParentId()) {
            if (p.equals(c.getId())) throw ErpException.unprocessable("CATEGORY_CYCLE", "A category cannot be placed under itself");
        }
        c.update(name, parentId);
        categories.saveAndFlush(c);
        audit.record("product_category.updated", "product_category", c.getId(), "Updated category " + c.getName(), Map.of());
        return view(c);
    }

    @Transactional
    public void deleteCategory(UUID id) {
        access.require("product:delete");
        ProductCategory c = loadCategory(id);
        if (products.existsByCompanyIdAndCategoryId(c.getCompanyId(), c.getId())) {
            throw ErpException.unprocessable("CATEGORY_IN_USE", "Products still use this category");
        }
        categories.delete(c);
        audit.record("product_category.deleted", "product_category", c.getId(), "Deleted category " + c.getName(), Map.of());
    }

    @Transactional(readOnly = true)
    public List<BrandView> brands() {
        access.require("product:read");
        return brands.findByCompanyIdOrderByNameAsc(access.requireCompanyId()).stream().map(CatalogService::view).toList();
    }

    @Transactional
    public BrandView createBrand(String name) {
        access.require("product:create");
        UUID companyId = access.requireCompanyId();
        if (brands.nameTaken(companyId, name.trim(), new UUID(0, 0))) {
            throw ErpException.conflict("BRAND_NAME_TAKEN", "Brand name already exists");
        }
        ProductBrand b = brands.saveAndFlush(new ProductBrand(companyId, name));
        audit.record("product_brand.created", "product_brand", b.getId(), "Created brand " + b.getName(), Map.of());
        return view(b);
    }

    @Transactional
    public BrandView updateBrand(UUID id, String name, Long version) {
        access.require("product:update");
        ProductBrand b = brands.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("brand"));
        checkVersion(version, b.getVersion());
        if (brands.nameTaken(b.getCompanyId(), name.trim(), b.getId())) {
            throw ErpException.conflict("BRAND_NAME_TAKEN", "Brand name already exists");
        }
        b.rename(name);
        brands.saveAndFlush(b);
        audit.record("product_brand.updated", "product_brand", b.getId(), "Updated brand " + b.getName(), Map.of());
        return view(b);
    }

    @Transactional
    public void deleteBrand(UUID id) {
        access.require("product:delete");
        ProductBrand b = brands.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("brand"));
        if (products.existsByCompanyIdAndBrandId(b.getCompanyId(), b.getId())) {
            throw ErpException.unprocessable("BRAND_IN_USE", "Products still use this brand");
        }
        brands.delete(b);
        audit.record("product_brand.deleted", "product_brand", b.getId(), "Deleted brand " + b.getName(), Map.of());
    }

    // ----------------------------------------------------------------

    private void requireFreeCategoryName(UUID companyId, String name, UUID self) {
        if (categories.nameTaken(companyId, name.trim(), self)) {
            throw ErpException.conflict("CATEGORY_NAME_TAKEN", "Category name already exists");
        }
    }

    private ProductCategory loadCategory(UUID id) {
        return categories.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("category"));
    }

    private static void checkVersion(Long expected, Long actual) {
        if (expected == null || actual == null || expected.longValue() != actual.longValue()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The record was modified by someone else. Reload and try again.");
        }
    }

    private static CategoryView view(ProductCategory c) {
        return new CategoryView(c.getId(), c.getName(), c.getParentId(), c.getVersion() == null ? 0 : c.getVersion());
    }

    private static BrandView view(ProductBrand b) {
        return new BrandView(b.getId(), b.getName(), b.getVersion() == null ? 0 : b.getVersion());
    }
}
