package com.company.erp.modules.workflow.domain;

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

/** A change to product data other departments already use (SYS-05 step 9). They are only told once somebody else approved it. */
@Entity
@Table(name = "wf_changes")
public class Change extends BaseEntity {

    /** What changes; a price change always touches the checkout. */
    public record Content(ChangeKind kind, String description, String oldValue, String newValue, LocalDate effectiveDate, String versionRef, String link,
            boolean liveImpact) {
    }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "number", nullable = false, updatable = false)
    private String number;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_department", nullable = false, updatable = false)
    private Department sourceDepartment;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false)
    private ChangeKind kind;

    @Column(name = "description", nullable = false, updatable = false)
    private String description;

    @Column(name = "old_value", nullable = false, updatable = false)
    private String oldValue;

    @Column(name = "new_value", nullable = false, updatable = false)
    private String newValue;

    @Column(name = "effective_date", nullable = false, updatable = false)
    private LocalDate effectiveDate;

    @Column(name = "version_ref", nullable = false, updatable = false)
    private String versionRef;

    @Column(name = "link", updatable = false)
    private String link;

    @Column(name = "live_impact", nullable = false, updatable = false)
    private boolean liveImpact;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ChangeStatus status = ChangeStatus.PROPOSED;

    @Column(name = "author_id", nullable = false, updatable = false)
    private UUID authorId;

    @Column(name = "decided_by")
    private UUID decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decision_note")
    private String decisionNote;

    protected Change() {
    }

    public Change(String number, WorkflowProduct product, Department source, Content c, UUID authorId) {
        this.companyId = product.getCompanyId();
        this.productId = product.getId();
        this.number = number;
        this.sourceDepartment = source;
        this.kind = c.kind();
        this.description = c.description().trim();
        this.oldValue = c.oldValue().trim();
        this.newValue = c.newValue().trim();
        this.effectiveDate = c.effectiveDate();
        this.versionRef = c.versionRef().trim();
        this.link = c.link() == null || c.link().isBlank() ? null : c.link().trim();
        this.liveImpact = c.liveImpact() || c.kind() == ChangeKind.PRICE;
        this.authorId = authorId;
    }

    public void decide(boolean approved, String note, UUID by, Instant now) {
        requireProposed();
        status = approved ? ChangeStatus.APPROVED : ChangeStatus.REJECTED;
        decisionNote = note == null || note.isBlank() ? null : note.trim();
        decidedBy = by;
        decidedAt = now;
    }

    public void withdraw() {
        requireProposed();
        status = ChangeStatus.WITHDRAWN;
    }

    private void requireProposed() {
        if (status != ChangeStatus.PROPOSED) throw ErpException.unprocessable("INVALID_STATUS", "The change was already decided");
    }

    /** Price, checkout or running ads (SYS-04): the director is told and nothing is launched until it is done. */
    public boolean isCritical() {
        return liveImpact;
    }

    public UUID getCompanyId() { return companyId; }
    public String getNumber() { return number; }
    public UUID getProductId() { return productId; }
    public Department getSourceDepartment() { return sourceDepartment; }
    public ChangeKind getKind() { return kind; }
    public String getDescription() { return description; }
    public String getOldValue() { return oldValue; }
    public String getNewValue() { return newValue; }
    public LocalDate getEffectiveDate() { return effectiveDate; }
    public String getVersionRef() { return versionRef; }
    public String getLink() { return link; }
    public ChangeStatus getStatus() { return status; }
    public UUID getAuthorId() { return authorId; }
    public UUID getDecidedBy() { return decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public String getDecisionNote() { return decisionNote; }
}
