package com.company.erp.modules.inventory.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;

/** Append-only ledger entry (UPDATE is rejected by a database trigger). quantity is signed. */
@Entity
@Immutable
@Table(name = "stock_movements")
public class StockMovement {

    public enum Type { RECEIPT, ISSUE, TRANSFER_OUT, TRANSFER_IN, ADJUSTMENT, SALE }

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "variant_id", nullable = false)
    private UUID variantId;

    @Column(name = "document_id")
    private UUID documentId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Type type;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "unit_cost", nullable = false, precision = 19, scale = 4)
    private BigDecimal unitCost;

    @Column(name = "on_hand_after", nullable = false)
    private int onHandAfter;

    @Column(name = "avg_cost_after", nullable = false, precision = 19, scale = 4)
    private BigDecimal avgCostAfter;

    @Column(name = "idempotency_key", nullable = false, length = 150)
    private String idempotencyKey;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected StockMovement() {
    }

    public StockMovement(UUID companyId, UUID warehouseId, UUID variantId, UUID documentId, Type type, int quantity,
            BigDecimal unitCost, int onHandAfter, BigDecimal avgCostAfter, String idempotencyKey, UUID createdBy, Instant occurredAt) {
        this.companyId = companyId;
        this.warehouseId = warehouseId;
        this.variantId = variantId;
        this.documentId = documentId;
        this.type = type;
        this.quantity = quantity;
        this.unitCost = unitCost;
        this.onHandAfter = onHandAfter;
        this.avgCostAfter = avgCostAfter;
        this.idempotencyKey = idempotencyKey;
        this.createdBy = createdBy;
        this.occurredAt = occurredAt;
    }

    public UUID getId() { return id; }
    public UUID getCompanyId() { return companyId; }
    public UUID getWarehouseId() { return warehouseId; }
    public UUID getVariantId() { return variantId; }
    public UUID getDocumentId() { return documentId; }
    public Type getType() { return type; }
    public int getQuantity() { return quantity; }
    public BigDecimal getUnitCost() { return unitCost; }
    public int getOnHandAfter() { return onHandAfter; }
    public BigDecimal getAvgCostAfter() { return avgCostAfter; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getOccurredAt() { return occurredAt; }
}
