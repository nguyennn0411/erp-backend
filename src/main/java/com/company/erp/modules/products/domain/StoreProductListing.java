package com.company.erp.modules.products.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

/** How a product is listed in one store (Shopify-owned data, read-only in ERP). */
@Entity
@Table(name = "store_product_listings")
public class StoreProductListing {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "external_id", nullable = false, updatable = false, length = 255)
    private String externalId;

    @Column(length = 255)
    private String handle;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "external_updated_at")
    private Instant externalUpdatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected StoreProductListing() {
    }

    public StoreProductListing(UUID companyId, UUID storeId, UUID productId, String externalId) {
        this.companyId = companyId;
        this.storeId = storeId;
        this.productId = productId;
        this.externalId = externalId;
    }

    @PrePersist
    @PreUpdate
    void touch() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    public void apply(String handle, String title, String status, Instant externalUpdatedAt) {
        this.handle = handle;
        this.title = title == null || title.isBlank() ? "(untitled)" : title.trim();
        this.status = status == null ? "ACTIVE" : status;
        this.externalUpdatedAt = externalUpdatedAt;
        this.deletedAt = null;
    }

    public void markDeleted(Instant at) {
        this.deletedAt = at;
    }

    public UUID getId() { return id; }
    public UUID getCompanyId() { return companyId; }
    public UUID getStoreId() { return storeId; }
    public UUID getProductId() { return productId; }
    public String getExternalId() { return externalId; }
    public String getHandle() { return handle; }
    public String getTitle() { return title; }
    public String getStatus() { return status; }
    public Instant getExternalUpdatedAt() { return externalUpdatedAt; }
    public Instant getDeletedAt() { return deletedAt; }
}
