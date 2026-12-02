package com.company.erp.modules.inventory.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** Business document explaining a group of stock movements. COUNT documents start as DRAFT. */
@Entity
@Table(name = "stock_documents")
public class StockDocument extends BaseEntity {

    public enum Type { RECEIPT, ISSUE, TRANSFER, ADJUSTMENT, COUNT }

    public enum Status { DRAFT, POSTED, CANCELLED }

    public enum ReferenceType { PURCHASE_ORDER, FULFILLMENT }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 30, updatable = false)
    private String number;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private Type type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "warehouse_id", nullable = false, updatable = false)
    private UUID warehouseId;

    @Column(name = "target_warehouse_id", updatable = false)
    private UUID targetWarehouseId;

    @Column(length = 500)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "reference_type", length = 30, updatable = false)
    private ReferenceType referenceType;

    @Column(name = "reference_id", updatable = false)
    private UUID referenceId;

    @Column(name = "request_id", length = 100, updatable = false)
    private String requestId;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "posted_by")
    private UUID postedBy;

    @Column(name = "posted_at")
    private Instant postedAt;

    protected StockDocument() {
    }

    public StockDocument(UUID companyId, String number, Type type, UUID warehouseId, UUID targetWarehouseId, String reason,
            ReferenceType referenceType, UUID referenceId, String requestId, UUID createdBy) {
        this.companyId = companyId;
        this.number = number;
        this.type = type;
        this.status = Status.DRAFT;
        this.warehouseId = warehouseId;
        this.targetWarehouseId = targetWarehouseId;
        this.reason = reason == null || reason.isBlank() ? null : reason.trim();
        this.referenceType = referenceType;
        this.referenceId = referenceId;
        this.requestId = requestId == null || requestId.isBlank() ? null : requestId.trim();
        this.createdBy = createdBy;
    }

    public void posted(UUID by, Instant at) {
        if (status != Status.DRAFT) throw new IllegalStateException("not a draft");
        this.status = Status.POSTED;
        this.postedBy = by;
        this.postedAt = at;
    }

    public void cancelled() {
        if (status != Status.DRAFT) throw new IllegalStateException("not a draft");
        this.status = Status.CANCELLED;
    }

    public UUID getCompanyId() { return companyId; }
    public String getNumber() { return number; }
    public Type getType() { return type; }
    public Status getStatus() { return status; }
    public UUID getWarehouseId() { return warehouseId; }
    public UUID getTargetWarehouseId() { return targetWarehouseId; }
    public String getReason() { return reason; }
    public ReferenceType getReferenceType() { return referenceType; }
    public UUID getReferenceId() { return referenceId; }
    public String getRequestId() { return requestId; }
    public UUID getCreatedBy() { return createdBy; }
    public UUID getPostedBy() { return postedBy; }
    public Instant getPostedAt() { return postedAt; }
}
