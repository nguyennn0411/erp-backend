package com.company.erp.modules.customers.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

/** The customer's profile in one store: Shopify id and the order statistics Shopify reports. */
@Entity
@Table(name = "customer_store_links")
public class CustomerStoreLink {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "external_id", nullable = false, updatable = false, length = 255)
    private String externalId;

    @Column(name = "orders_count", nullable = false)
    private long ordersCount;

    @Column(name = "amount_spent", nullable = false, precision = 19, scale = 2)
    private BigDecimal amountSpent = BigDecimal.ZERO;

    @Column(length = 3)
    private String currency;

    @Column(name = "external_updated_at")
    private Instant externalUpdatedAt;

    @Column(name = "redacted_at")
    private Instant redactedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CustomerStoreLink() {
    }

    public CustomerStoreLink(UUID companyId, UUID customerId, UUID storeId, String externalId) {
        this.companyId = companyId;
        this.customerId = customerId;
        this.storeId = storeId;
        this.externalId = externalId;
    }

    @PrePersist
    @PreUpdate
    void touch() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    public void apply(long ordersCount, BigDecimal amountSpent, String currency, Instant updatedAt) {
        this.ordersCount = ordersCount;
        this.amountSpent = amountSpent == null ? BigDecimal.ZERO : amountSpent;
        this.currency = currency;
        this.externalUpdatedAt = updatedAt;
    }

    public void redact(Instant at) {
        this.redactedAt = at;
    }

    public UUID getId() { return id; }
    public UUID getCompanyId() { return companyId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getStoreId() { return storeId; }
    public String getExternalId() { return externalId; }
    public long getOrdersCount() { return ordersCount; }
    public BigDecimal getAmountSpent() { return amountSpent; }
    public String getCurrency() { return currency; }
    public Instant getExternalUpdatedAt() { return externalUpdatedAt; }
    public Instant getRedactedAt() { return redactedAt; }
}
