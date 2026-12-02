package com.company.erp.modules.products.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** Internal catalog product (ERP-owned). Store-specific data lives in {@link StoreProductListing}. */
@Entity
@Table(name = "products")
public class Product extends BaseEntity {

    public enum Status { ACTIVE, DRAFT, ARCHIVED }

    public enum Source { INTERNAL, SHOPIFY }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 300)
    private String name;

    @Column(columnDefinition = "text")
    private String description;

    @Column(length = 255)
    private String vendor;

    @Column(name = "product_type", length = 255)
    private String productType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private Source source;

    @Column(name = "category_id")
    private UUID categoryId;

    @Column(name = "brand_id")
    private UUID brandId;

    protected Product() {
    }

    public Product(UUID companyId, String name, Source source) {
        this.companyId = companyId;
        this.name = name.trim();
        this.source = source;
    }

    public void update(String name, String description, String vendor, String productType, Status status) {
        this.name = name.trim();
        this.description = description == null || description.isBlank() ? null : description;
        this.vendor = vendor == null || vendor.isBlank() ? null : vendor.trim();
        this.productType = productType == null || productType.isBlank() ? null : productType.trim();
        if (status != null) this.status = status;
    }

    /** ERP-owned classification; never overwritten by store imports. */
    public void classify(UUID categoryId, UUID brandId) {
        this.categoryId = categoryId;
        this.brandId = brandId;
    }

    public UUID getCategoryId() { return categoryId; }
    public UUID getBrandId() { return brandId; }
    public UUID getCompanyId() { return companyId; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getVendor() { return vendor; }
    public String getProductType() { return productType; }
    public Status getStatus() { return status; }
    public Source getSource() { return source; }
}
