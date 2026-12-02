package com.company.erp.modules.products.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.products.application.CatalogService;
import com.company.erp.modules.products.application.CatalogService.BrandView;
import com.company.erp.modules.products.application.CatalogService.CategoryView;
import com.company.erp.modules.products.application.ProductService;
import com.company.erp.modules.products.application.ProductService.ProductDetail;
import com.company.erp.modules.products.application.ProductService.ProductInput;
import com.company.erp.modules.products.application.ProductService.ProductRow;
import com.company.erp.modules.products.application.ProductService.VariantInput;
import com.company.erp.modules.products.domain.Product;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Products")
class ProductController {

    private static final Map<String, String> SORTS = Map.of("name", "name", "updatedAt", "updatedAt", "status", "status");

    record VariantRequest(@Size(max = 255) String sku, @Size(max = 300) String title, @Size(max = 255) String barcode,
            @Size(max = 20) String unit, Long version) {
        VariantInput input() {
            return new VariantInput(sku, title, barcode, unit);
        }
    }

    record ProductRequest(@NotBlank @Size(max = 300) String name, @Size(max = 512000) String description,
            @Size(max = 255) String vendor, @Size(max = 255) String productType, Product.Status status, UUID categoryId,
            UUID brandId, Long version, @Valid List<VariantRequest> variants) {
        ProductInput input() {
            return new ProductInput(name, description, vendor, productType, status, categoryId, brandId);
        }
    }

    record NameRequest(@NotBlank @Size(max = 150) String name, UUID parentId, Long version) {
    }

    private final ProductService service;
    private final CatalogService catalog;

    ProductController(ProductService service, CatalogService catalog) {
        this.service = service;
        this.catalog = catalog;
    }

    @GetMapping("/products")
    PageResponse<ProductRow> list(@RequestParam(required = false) String q, @RequestParam(required = false) Product.Status status,
            @RequestParam(required = false) UUID storeId, @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) UUID brandId, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        return service.list(q, status, storeId, categoryId, brandId, PageQuery.of(page, size, sort, SORTS, Sort.by("name")));
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    ProductDetail create(@Valid @RequestBody ProductRequest r) {
        if (r.variants() == null || r.variants().isEmpty()) {
            return service.create(r.input(), List.of(new VariantInput(null, null, null, null)));
        }
        return service.create(r.input(), r.variants().stream().map(VariantRequest::input).toList());
    }

    @GetMapping("/products/{id}")
    ProductDetail get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PutMapping("/products/{id}")
    ProductDetail update(@PathVariable UUID id, @Valid @RequestBody ProductRequest r) {
        return service.update(id, r.input(), r.version());
    }

    @PostMapping("/products/{id}/variants")
    @ResponseStatus(HttpStatus.CREATED)
    ProductDetail addVariant(@PathVariable UUID id, @Valid @RequestBody VariantRequest r) {
        return service.addVariant(id, r.input());
    }

    @PutMapping("/products/{id}/variants/{variantId}")
    ProductDetail updateVariant(@PathVariable UUID id, @PathVariable UUID variantId, @Valid @RequestBody VariantRequest r) {
        return service.updateVariant(id, variantId, r.input(), r.version());
    }

    record VariantOption(UUID id, UUID productId, String productName, String sku, String title, String unit, String label) {
    }

    @GetMapping("/product-variants/lookup")
    List<VariantOption> lookup(@RequestParam(required = false) String q) {
        return service.lookup(q).stream().map(v -> new VariantOption(v.id(), v.productId(), v.productName(), v.sku(), v.title(), v.unit(),
                v.label())).toList();
    }

    // ---------------------------------------------------------------- categories & brands

    @GetMapping("/product-categories")
    List<CategoryView> categories() {
        return catalog.categories();
    }

    @PostMapping("/product-categories")
    @ResponseStatus(HttpStatus.CREATED)
    CategoryView createCategory(@Valid @RequestBody NameRequest r) {
        return catalog.createCategory(r.name(), r.parentId());
    }

    @PutMapping("/product-categories/{id}")
    CategoryView updateCategory(@PathVariable UUID id, @Valid @RequestBody NameRequest r) {
        return catalog.updateCategory(id, r.name(), r.parentId(), r.version());
    }

    @DeleteMapping("/product-categories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteCategory(@PathVariable UUID id) {
        catalog.deleteCategory(id);
    }

    @GetMapping("/product-brands")
    List<BrandView> brands() {
        return catalog.brands();
    }

    @PostMapping("/product-brands")
    @ResponseStatus(HttpStatus.CREATED)
    BrandView createBrand(@Valid @RequestBody NameRequest r) {
        return catalog.createBrand(r.name());
    }

    @PutMapping("/product-brands/{id}")
    BrandView updateBrand(@PathVariable UUID id, @Valid @RequestBody NameRequest r) {
        return catalog.updateBrand(id, r.name(), r.version());
    }

    @DeleteMapping("/product-brands/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteBrand(@PathVariable UUID id) {
        catalog.deleteBrand(id);
    }

}
