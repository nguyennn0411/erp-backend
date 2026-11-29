package com.company.erp.modules.products.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

/** A variant as sold in one store: price and inventory quantity reported by Shopify. */
@Entity
@Table(name = "store_variant_listings")
public class StoreVariantListing {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "listing_id", nullable = false)
    private UUID listingId;

    @Column(name = "variant_id", nullable = false)
    private UUID variantId;

    @Column(name = "external_id", nullable = false, updatable = false, length = 255)
    private String externalId;

    @Column(length = 255)
    private String sku;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal price;

    @Column(length = 3)
    private String currency;

    @Column(name = "inventory_quantity")
    private Integer inventoryQuantity;

    @Column(name = "external_updated_at")
    private Instant externalUpdatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected StoreVariantListing() {
    }

    public StoreVariantListing(UUID companyId, UUID storeId, UUID listingId, UUID variantId, String externalId) {
        this.companyId = companyId;
        this.storeId = storeId;
        this.listingId = listingId;
        this.variantId = variantId;
        this.externalId = externalId;
    }

    @PrePersist
    @PreUpdate
    void touch() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    public void apply(String sku, String title, BigDecimal price, String currency, Integer inventoryQuantity, Instant updatedAt) {
        this.sku = sku == null || sku.isBlank() ? null : sku.trim();
        this.title = title == null || title.isBlank() ? "Default" : title.trim();
        this.price = price == null ? BigDecimal.ZERO : price;
        this.currency = currency;
        this.inventoryQuantity = inventoryQuantity;
        this.externalUpdatedAt = updatedAt;
        this.deletedAt = null;
    }

    public void markDeleted(Instant at) {
        this.deletedAt = at;
    }

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public UUID getListingId() { return listingId; }
    public UUID getVariantId() { return variantId; }
    public String getExternalId() { return externalId; }
    public String getSku() { return sku; }
    public String getTitle() { return title; }
    public BigDecimal getPrice() { return price; }
    public String getCurrency() { return currency; }
    public Integer getInventoryQuantity() { return inventoryQuantity; }
    public Instant getDeletedAt() { return deletedAt; }
}
