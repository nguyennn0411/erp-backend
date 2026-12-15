package com.company.erp.modules.inventory.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * A shipment of (part of) an order. With a warehouse, its stock document holds the SALE movements; without one (made-to-order
 * goods not kept in stock) it only records what shipped. {@code shopifyStatus} tracks pushing it to the store.
 */
@Entity
@Table(name = "fulfillments")
public class Fulfillment {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "warehouse_id", updatable = false)
    private UUID warehouseId;

    @Column(nullable = false, length = 30, updatable = false)
    private String number;

    @Column(name = "document_id", updatable = false)
    private UUID documentId;

    @Column(name = "tracking_company", length = 100)
    private String trackingCompany;

    @Column(name = "tracking_number", length = 100)
    private String trackingNumber;

    @Column(name = "tracking_url", length = 500)
    private String trackingUrl;

    @Column(name = "notify_customer", nullable = false)
    private boolean notifyCustomer = true;

    public enum ShopifyStatus { NOT_APPLICABLE, PENDING, SYNCED, FAILED }

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(name = "shopify_status", nullable = false, length = 20)
    private ShopifyStatus shopifyStatus = ShopifyStatus.NOT_APPLICABLE;

    @Column(name = "shopify_fulfillment_id", length = 255)
    private String shopifyFulfillmentId;

    @Column(name = "shopify_error", length = 500)
    private String shopifyError;

    @Column(name = "request_id", length = 100, updatable = false)
    private String requestId;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Fulfillment() {
    }

    public Fulfillment(UUID id, UUID companyId, UUID orderId, UUID warehouseId, String number, UUID documentId,
            String trackingCompany, String trackingNumber, String requestId, UUID createdBy) {
        this.requestId = requestId == null || requestId.isBlank() ? null : requestId.trim();
        this.id = id;
        this.companyId = companyId;
        this.orderId = orderId;
        this.warehouseId = warehouseId;
        this.number = number;
        this.documentId = documentId;
        this.trackingCompany = trackingCompany == null || trackingCompany.isBlank() ? null : trackingCompany.trim();
        this.trackingNumber = trackingNumber == null || trackingNumber.isBlank() ? null : trackingNumber.trim();
        this.createdBy = createdBy;
    }

    public void tracking(String url, boolean notify) {
        this.trackingUrl = url == null || url.isBlank() ? null : url.trim();
        this.notifyCustomer = notify;
    }

    public void shopifyPending() {
        this.shopifyStatus = ShopifyStatus.PENDING;
        this.shopifyError = null;
    }

    public void shopifySynced(String externalId) {
        this.shopifyStatus = ShopifyStatus.SYNCED;
        this.shopifyFulfillmentId = externalId;
        this.shopifyError = null;
    }

    public void shopifyFailed(String error) {
        this.shopifyStatus = ShopifyStatus.FAILED;
        this.shopifyError = error == null ? null : error.length() > 500 ? error.substring(0, 500) : error;
    }

    public void shopifyNotApplicable() {
        this.shopifyStatus = ShopifyStatus.NOT_APPLICABLE;
    }

    @PrePersist
    void onPersist() {
        createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getCompanyId() { return companyId; }
    public UUID getOrderId() { return orderId; }
    public UUID getWarehouseId() { return warehouseId; }
    public String getNumber() { return number; }
    public UUID getDocumentId() { return documentId; }
    public String getTrackingCompany() { return trackingCompany; }
    public String getTrackingNumber() { return trackingNumber; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public String getTrackingUrl() { return trackingUrl; }
    public boolean isNotifyCustomer() { return notifyCustomer; }
    public ShopifyStatus getShopifyStatus() { return shopifyStatus; }
    public String getShopifyFulfillmentId() { return shopifyFulfillmentId; }
    public String getShopifyError() { return shopifyError; }
    public String getRequestId() { return requestId; }
}
