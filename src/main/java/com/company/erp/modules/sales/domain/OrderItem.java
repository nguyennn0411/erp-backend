package com.company.erp.modules.sales.domain;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.ColumnTransformer;

@Entity
@Table(name = "order_items")
public class OrderItem {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "external_id", nullable = false, updatable = false, length = 255)
    private String externalId;

    @Column(nullable = false, length = 500)
    private String title;

    @Column(name = "variant_title", length = 300)
    private String variantTitle;

    @Column(length = 255)
    private String sku;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "current_quantity", nullable = false)
    private int currentQuantity;

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal unitPrice;

    @Column(name = "external_variant_id", length = 255)
    private String externalVariantId;

    @Column(name = "variant_id")
    private UUID variantId;

    /** JSON array of {key, value} (personalisation). */
    @Column(name = "custom_attributes", nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String customAttributes = "[]";

    protected OrderItem() {
    }

    public OrderItem(UUID companyId, UUID orderId, String externalId) {
        this.companyId = companyId;
        this.orderId = orderId;
        this.externalId = externalId;
    }

    public void apply(String title, String variantTitle, String sku, int quantity, int currentQuantity, BigDecimal unitPrice,
            String externalVariantId, UUID variantId) {
        this.title = title == null || title.isBlank() ? "(item)" : title;
        this.variantTitle = variantTitle;
        this.sku = sku;
        this.quantity = quantity;
        this.currentQuantity = currentQuantity;
        this.unitPrice = unitPrice == null ? BigDecimal.ZERO : unitPrice;
        this.externalVariantId = externalVariantId;
        this.variantId = variantId;
    }

    public void attributes(String json) {
        this.customAttributes = json == null ? "[]" : json;
    }

    public String getCustomAttributes() { return customAttributes; }
    public String getExternalVariantId() { return externalVariantId; }
    public UUID getId() { return id; }
    public UUID getOrderId() { return orderId; }
    public String getExternalId() { return externalId; }
    public String getTitle() { return title; }
    public String getVariantTitle() { return variantTitle; }
    public String getSku() { return sku; }
    public int getQuantity() { return quantity; }
    public int getCurrentQuantity() { return currentQuantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public UUID getVariantId() { return variantId; }
}
