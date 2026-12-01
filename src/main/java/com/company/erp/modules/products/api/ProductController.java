package com.company.erp.modules.products.api;

import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.products.application.ProductService;
import com.company.erp.modules.products.application.ProductService.ProductDetail;
import com.company.erp.modules.products.application.ProductService.ProductRow;
import com.company.erp.modules.products.domain.Product;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/products")
@Tag(name = "Products")
class ProductController {

    private static final Map<String, String> SORTS = Map.of("name", "name", "updatedAt", "updatedAt", "status", "status");

    record ProductRequest(@NotBlank @Size(max = 300) String name, @Size(max = 512000) String description,
            @Size(max = 255) String vendor, @Size(max = 255) String productType, Product.Status status, @NotNull Long version) {
    }

    private final ProductService service;

    ProductController(ProductService service) {
        this.service = service;
    }

    @GetMapping
    PageResponse<ProductRow> list(@RequestParam(required = false) String q, @RequestParam(required = false) Product.Status status,
            @RequestParam(required = false) UUID storeId, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        return service.list(q, status, storeId, PageQuery.of(page, size, sort, SORTS, Sort.by("name")));
    }

    @GetMapping("/{id}")
    ProductDetail get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    ProductDetail update(@PathVariable UUID id, @Valid @RequestBody ProductRequest r) {
        return service.update(id, r.name(), r.description(), r.vendor(), r.productType(), r.status(), r.version());
    }
}
