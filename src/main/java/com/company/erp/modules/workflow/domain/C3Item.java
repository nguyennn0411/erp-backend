package com.company.erp.modules.workflow.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The recorded result of one Go-Live item of a product; no row means pending. */
@Entity
@Table(name = "wf_c3_items")
public class C3Item {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_code", nullable = false, updatable = false)
    private C3Code itemCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private C3Status status;

    @Column(name = "evidence_form")
    private String evidenceForm;

    @Column(name = "evidence")
    private String evidence;

    @Column(name = "note")
    private String note;

    @Column(name = "checked_by")
    private UUID checkedBy;

    @Column(name = "checked_at", nullable = false)
    private Instant checkedAt;

    protected C3Item() {
    }

    public C3Item(UUID companyId, UUID productId, C3Code code) {
        this.companyId = companyId;
        this.productId = productId;
        this.itemCode = code;
    }

    public void set(C3Status status, String form, String evidence, String note, UUID by, Instant now) {
        this.status = status;
        this.evidenceForm = blank(form);
        this.evidence = blank(evidence);
        this.note = blank(note);
        this.checkedBy = by;
        this.checkedAt = now;
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public UUID getId() { return id; }
    public UUID getCompanyId() { return companyId; }
    public UUID getProductId() { return productId; }
    public C3Code getItemCode() { return itemCode; }
    public C3Status getStatus() { return status; }
    public String getEvidenceForm() { return evidenceForm; }
    public String getEvidence() { return evidence; }
    public String getNote() { return note; }
    public UUID getCheckedBy() { return checkedBy; }
    public Instant getCheckedAt() { return checkedAt; }
}
