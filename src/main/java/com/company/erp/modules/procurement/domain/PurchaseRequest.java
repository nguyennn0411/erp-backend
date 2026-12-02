package com.company.erp.modules.procurement.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.persistence.BaseEntity;

/** DRAFT → SUBMITTED → APPROVED | REJECTED; APPROVED → ORDERED (purchase order created); CANCELLED before ordering. */
@Entity
@Table(name = "purchase_requests")
public class PurchaseRequest extends BaseEntity {

    public enum Status { DRAFT, SUBMITTED, APPROVED, REJECTED, ORDERED, CANCELLED }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 30, updatable = false)
    private String number;

    @Column(name = "requester_id", nullable = false, updatable = false)
    private UUID requesterId;

    @Column(name = "department_id")
    private UUID departmentId;

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "needed_by")
    private LocalDate neededBy;

    @Column(length = 1000)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "decided_by")
    private UUID decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decision_note", length = 1000)
    private String decisionNote;

    @Column(name = "purchase_order_id")
    private UUID purchaseOrderId;

    protected PurchaseRequest() {
    }

    public PurchaseRequest(UUID companyId, String number, UUID requesterId) {
        this.companyId = companyId;
        this.number = number;
        this.requesterId = requesterId;
    }

    public void edit(UUID departmentId, UUID warehouseId, LocalDate neededBy, String reason) {
        require(Status.DRAFT);
        this.departmentId = departmentId;
        this.warehouseId = warehouseId;
        this.neededBy = neededBy;
        this.reason = reason == null || reason.isBlank() ? null : reason.trim();
    }

    public void submit(Instant at) {
        require(Status.DRAFT);
        status = Status.SUBMITTED;
        submittedAt = at;
    }

    public void decide(boolean approve, UUID by, Instant at, String note) {
        require(Status.SUBMITTED);
        status = approve ? Status.APPROVED : Status.REJECTED;
        decidedBy = by;
        decidedAt = at;
        decisionNote = note == null || note.isBlank() ? null : note.trim();
    }

    public void ordered(UUID purchaseOrderId) {
        require(Status.APPROVED);
        status = Status.ORDERED;
        this.purchaseOrderId = purchaseOrderId;
    }

    /** The purchase order created from this request was cancelled: the approval stands, a new order may be placed. */
    public void orderCancelled() {
        if (status == Status.ORDERED) {
            status = Status.APPROVED;
            purchaseOrderId = null;
        }
    }

    public void cancel() {
        if (status != Status.DRAFT && status != Status.SUBMITTED && status != Status.APPROVED) {
            throw ErpException.unprocessable("INVALID_STATUS", "A " + status.name().toLowerCase() + " request cannot be cancelled");
        }
        status = Status.CANCELLED;
    }

    private void require(Status expected) {
        if (status != expected) {
            throw ErpException.unprocessable("INVALID_STATUS",
                    "The request is " + status.name().toLowerCase() + " (expected " + expected.name().toLowerCase() + ")");
        }
    }

    public UUID getCompanyId() { return companyId; }
    public String getNumber() { return number; }
    public UUID getRequesterId() { return requesterId; }
    public UUID getDepartmentId() { return departmentId; }
    public UUID getWarehouseId() { return warehouseId; }
    public LocalDate getNeededBy() { return neededBy; }
    public String getReason() { return reason; }
    public Status getStatus() { return status; }
    public Instant getSubmittedAt() { return submittedAt; }
    public UUID getDecidedBy() { return decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public String getDecisionNote() { return decisionNote; }
    public UUID getPurchaseOrderId() { return purchaseOrderId; }
}
