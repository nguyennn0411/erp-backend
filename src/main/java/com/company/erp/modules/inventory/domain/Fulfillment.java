package com.company.erp.modules.inventory.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/** A shipment of (part of) an order from one warehouse; its stock document holds the SALE movements. */
@Entity
@Table(name = "fulfillments")
public class Fulfillment {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "warehouse_id", nullable = false, updatable = false)
    private UUID warehouseId;

    @Column(nullable = false, length = 30, updatable = false)
    private String number;

    @Column(name = "document_id", nullable = false, updatable = false)
    private UUID documentId;

    @Column(name = "tracking_company", length = 100)
    private String trackingCompany;

    @Column(name = "tracking_number", length = 100)
    private String trackingNumber;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Fulfillment() {
    }

    public Fulfillment(UUID id, UUID companyId, UUID orderId, UUID warehouseId, String number, UUID documentId,
            String trackingCompany, String trackingNumber, UUID createdBy) {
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
}
