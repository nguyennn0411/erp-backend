package com.company.erp.modules.workflow.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One of the 13 hand-off items of the C2 gate (F01 tab 06). */
@Entity
@Table(name = "wf_c2_items")
public class C2Item {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "item_no", nullable = false, updatable = false)
    private int itemNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private C2Status status = C2Status.MISSING;

    @Column(name = "note", length = 1000)
    private String note;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected C2Item() {
    }

    public C2Item(UUID companyId, UUID productId, int itemNo, Instant now) {
        this.companyId = companyId;
        this.productId = productId;
        this.itemNo = itemNo;
        this.updatedAt = now;
    }

    public void set(C2Status status, String note, UUID by, Instant now) {
        this.status = status;
        this.note = note == null || note.isBlank() ? null : note.trim();
        this.updatedBy = by;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getCompanyId() { return companyId; }
    public UUID getProductId() { return productId; }
    public int getItemNo() { return itemNo; }
    public C2Status getStatus() { return status; }
    public String getNote() { return note; }
    public UUID getUpdatedBy() { return updatedBy; }
    public Instant getUpdatedAt() { return updatedAt; }
}
