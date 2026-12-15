package com.company.erp.modules.sales.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import org.hibernate.annotations.ColumnTransformer;

import com.company.erp.shared.persistence.BaseEntity;

/** Order synced from a store. Shopify is the source of truth: the ERP copy is read-only. */
@Entity
@Table(name = "orders")
public class SalesOrder extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "external_id", nullable = false, updatable = false, length = 255)
    private String externalId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "customer_id")
    private UUID customerId;

    @Column(length = 320)
    private String email;

    @Column(name = "financial_status", length = 40)
    private String financialStatus;

    @Column(name = "fulfillment_status", length = 40)
    private String fulfillmentStatus;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "total_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalPrice;

    @Column(name = "total_refunded", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalRefunded = BigDecimal.ZERO;

    @Column(name = "item_count", nullable = false)
    private int itemCount;

    @Column(name = "placed_at", nullable = false)
    private Instant placedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "external_updated_at")
    private Instant externalUpdatedAt;

    @Column(length = 5000)
    private String note;

    @Column(name = "shipping_name", length = 255)
    private String shippingName;

    @Column(name = "shipping_phone", length = 50)
    private String shippingPhone;

    /** JSON of {@code SalesImport.ShippingData} (protected customer data). */
    @Column(name = "shipping_address", columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String shippingAddress;

    @Column(name = "shipping_method", length = 255)
    private String shippingMethod;

    protected SalesOrder() {
    }

    public SalesOrder(UUID companyId, UUID storeId, String externalId) {
        this.companyId = companyId;
        this.storeId = storeId;
        this.externalId = externalId;
    }

    public void apply(String name, UUID customerId, String email, String financialStatus, String fulfillmentStatus, String currency,
            BigDecimal totalPrice, BigDecimal totalRefunded, int itemCount, Instant placedAt, Instant cancelledAt, Instant closedAt,
            Instant externalUpdatedAt) {
        this.name = name;
        this.customerId = customerId;
        this.email = email == null || email.isBlank() ? null : email.trim().toLowerCase();
        this.financialStatus = financialStatus;
        this.fulfillmentStatus = fulfillmentStatus;
        this.currency = currency;
        this.totalPrice = totalPrice;
        this.totalRefunded = totalRefunded == null ? BigDecimal.ZERO : totalRefunded;
        this.itemCount = itemCount;
        this.placedAt = placedAt;
        this.cancelledAt = cancelledAt;
        this.closedAt = closedAt;
        this.externalUpdatedAt = externalUpdatedAt;
    }

    public void shipping(String note, String shippingName, String shippingPhone, String shippingAddressJson, String shippingMethod) {
        this.note = cut(note, 5000);
        this.shippingName = cut(shippingName, 255);
        this.shippingPhone = cut(shippingPhone, 50);
        this.shippingAddress = shippingAddressJson;
        this.shippingMethod = cut(shippingMethod, 255);
    }

    private static String cut(String s, int max) {
        if (s == null || s.isBlank()) return null;
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    public void redactEmail() {
        this.email = null;
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getStoreId() { return storeId; }
    public String getExternalId() { return externalId; }
    public String getName() { return name; }
    public UUID getCustomerId() { return customerId; }
    public String getEmail() { return email; }
    public String getFinancialStatus() { return financialStatus; }
    public String getFulfillmentStatus() { return fulfillmentStatus; }
    public String getCurrency() { return currency; }
    public BigDecimal getTotalPrice() { return totalPrice; }
    public BigDecimal getTotalRefunded() { return totalRefunded; }
    public int getItemCount() { return itemCount; }
    public Instant getPlacedAt() { return placedAt; }
    public Instant getCancelledAt() { return cancelledAt; }
    public Instant getClosedAt() { return closedAt; }
    public Instant getExternalUpdatedAt() { return externalUpdatedAt; }
    public String getNote() { return note; }
    public String getShippingName() { return shippingName; }
    public String getShippingPhone() { return shippingPhone; }
    public String getShippingAddress() { return shippingAddress; }
    public String getShippingMethod() { return shippingMethod; }
}
