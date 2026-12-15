package com.company.erp.modules.sales.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.persistence.BaseEntity;

/**
 * ERP-owned processing state of a store order (self-fulfillment): NEW → IN_PRODUCTION → READY_TO_SHIP → SHIPPED,
 * ON_HOLD from any open stage. SHIPPED is set by recording a shipment (or when the store reports the order fulfilled);
 * CANCELLED comes from the store. An order cancelled or changed after production started is flagged for attention.
 */
@Entity
@Table(name = "order_work")
public class OrderWork extends BaseEntity {

    public enum Stage {
        NEW, IN_PRODUCTION, READY_TO_SHIP, SHIPPED, ON_HOLD, CANCELLED;

        public boolean open() {
            return this != SHIPPED && this != CANCELLED;
        }

        boolean started() {
            return this == IN_PRODUCTION || this == READY_TO_SHIP || this == ON_HOLD;
        }
    }

    public enum Flag { CANCELLED_AFTER_START, CHANGED_AFTER_START }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Stage stage;

    @Column(name = "assignee_user_id")
    private UUID assigneeUserId;

    @Column(name = "due_at")
    private Instant dueAt;

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private Flag flag;

    @Column(name = "internal_note", length = 2000)
    private String internalNote;

    @Column(name = "items_signature", length = 64)
    private String itemsSignature;

    @Column(name = "stage_changed_at", nullable = false)
    private Instant stageChangedAt;

    protected OrderWork() {
    }

    public OrderWork(UUID companyId, UUID orderId, Stage stage, Instant dueAt, String itemsSignature, Instant now) {
        this.companyId = companyId;
        this.orderId = orderId;
        this.stage = stage;
        this.dueAt = dueAt;
        this.itemsSignature = itemsSignature;
        this.stageChangedAt = now;
    }

    /** Manual move on the board. */
    public void move(Stage target, Instant now) {
        if (target == stage) return;
        if (!stage.open()) {
            throw ErpException.unprocessable("STAGE_CLOSED", "The order is already " + stage.name().toLowerCase());
        }
        if (target == Stage.SHIPPED || target == Stage.CANCELLED) {
            throw ErpException.unprocessable("INVALID_STAGE", "Record a shipment to mark the order shipped");
        }
        set(target, now);
    }

    public void shipped(Instant now) {
        if (stage != Stage.SHIPPED) set(Stage.SHIPPED, now);
    }

    /** A partial shipment of a NEW order means work has started. */
    public void partiallyShipped(Instant now) {
        if (stage == Stage.NEW) set(Stage.READY_TO_SHIP, now);
    }

    public void cancelled(Instant now) {
        if (stage == Stage.CANCELLED) return;
        if (stage.started()) flag = Flag.CANCELLED_AFTER_START;
        set(Stage.CANCELLED, now);
    }

    /** The store changed the order's items / personalisation. */
    public void itemsChanged(String signature) {
        if (signature == null || signature.equals(itemsSignature)) return;
        if (stage.started() && flag == null) flag = Flag.CHANGED_AFTER_START;
        itemsSignature = signature;
    }

    public void assign(UUID userId) {
        this.assigneeUserId = userId;
    }

    public void note(String note) {
        this.internalNote = note == null || note.isBlank() ? null : note.trim();
    }

    public void acknowledge() {
        this.flag = null;
    }

    private void set(Stage s, Instant now) {
        this.stage = s;
        this.stageChangedAt = now;
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getOrderId() { return orderId; }
    public Stage getStage() { return stage; }
    public UUID getAssigneeUserId() { return assigneeUserId; }
    public Instant getDueAt() { return dueAt; }
    public Flag getFlag() { return flag; }
    public String getInternalNote() { return internalNote; }
    public String getItemsSignature() { return itemsSignature; }
    public Instant getStageChangedAt() { return stageChangedAt; }
}
