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

/** Product moving from R&amp;D to Ads (F26 tab 02) and the state of its C2 hand-off gate. */
@Entity
@Table(name = "wf_products")
public class WorkflowProduct extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "code", nullable = false, length = 40)
    private String code;

    @Column(name = "name", nullable = false, length = 300)
    private String name;

    @Column(name = "erp_product_id")
    private UUID erpProductId;

    @Column(name = "owner_user_id")
    private UUID ownerUserId;

    @Column(name = "target_launch")
    private LocalDate targetLaunch;

    @Column(name = "note", length = 2000)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(name = "c2_status", nullable = false, length = 20)
    private C2Gate c2Status = C2Gate.PENDING;

    @Column(name = "c2_submitted_by")
    private UUID c2SubmittedBy;

    @Column(name = "c2_submitted_at")
    private Instant c2SubmittedAt;

    @Column(name = "c2_approved_by")
    private UUID c2ApprovedBy;

    @Column(name = "c2_approved_at")
    private Instant c2ApprovedAt;

    @Column(name = "web_eligible", nullable = false)
    private boolean webEligible;

    @Column(name = "ads_eligible", nullable = false)
    private boolean adsEligible;

    @Column(name = "c3_evidence", length = 1000)
    private String c3Evidence;

    protected WorkflowProduct() {
    }

    public WorkflowProduct(UUID companyId, String code, String name) {
        this.companyId = companyId;
        this.code = code.trim().toUpperCase();
        this.name = name.trim();
    }

    public void edit(String name, UUID erpProductId, UUID ownerUserId, LocalDate targetLaunch, String note) {
        this.name = name.trim();
        this.erpProductId = erpProductId;
        this.ownerUserId = ownerUserId;
        this.targetLaunch = targetLaunch;
        this.note = note == null || note.isBlank() ? null : note.trim();
    }

    public boolean c2Complete() {
        return c2Status == C2Gate.HANDOFF_COMPLETE;
    }

    /** Any change of the hand-off data withdraws a pending submission; a completed gate must be reopened first. */
    public void c2Edited() {
        if (c2Complete()) throw ErpException.unprocessable("C2_LOCKED", "C2 is complete; reopen it before changing the hand-off data");
        c2Status = C2Gate.PENDING;
        c2SubmittedBy = null;
        c2SubmittedAt = null;
    }

    public void submitC2(UUID by, Instant now) {
        if (c2Status != C2Gate.PENDING) throw ErpException.unprocessable("INVALID_STATUS", "C2 was already submitted");
        c2Status = C2Gate.SUBMITTED;
        c2SubmittedBy = by;
        c2SubmittedAt = now;
    }

    public void approveC2(UUID by, Instant now) {
        if (c2Status != C2Gate.SUBMITTED) throw ErpException.unprocessable("INVALID_STATUS", "Submit C2 for approval first");
        if (by.equals(c2SubmittedBy)) throw ErpException.forbidden("SELF_APPROVAL_FORBIDDEN", "The person who submitted C2 cannot approve it");
        c2Status = C2Gate.HANDOFF_COMPLETE;
        c2ApprovedBy = by;
        c2ApprovedAt = now;
    }

    /** Rejects a submission or reopens a completed gate; Go-Live eligibility falls with it. */
    public void reopenC2() {
        if (c2Status == C2Gate.PENDING) throw ErpException.unprocessable("INVALID_STATUS", "C2 is already open");
        c2Status = C2Gate.PENDING;
        c2SubmittedBy = null;
        c2SubmittedAt = null;
        c2ApprovedBy = null;
        c2ApprovedAt = null;
        webEligible = false;
        adsEligible = false;
        c3Evidence = null;
    }

    public void goLive(boolean web, boolean ads, String evidence) {
        if (web && !c2Complete()) throw ErpException.unprocessable("C2_NOT_COMPLETE", "C2 must be complete first");
        if (ads && !web) throw ErpException.unprocessable("ADS_BEFORE_WEB", "Ads can only be enabled after the web publish check");
        if (web && (evidence == null || evidence.isBlank())) throw ErpException.badRequest("EVIDENCE_REQUIRED", "Link the F27 C3 record as evidence");
        this.webEligible = web;
        this.adsEligible = ads;
        this.c3Evidence = web ? evidence.trim() : null;
    }

    /** F26 "Stage". */
    public String stage() {
        if (!c2Complete()) return "RND_HANDOFF";
        if (!webEligible) return "BUILD";
        return adsEligible ? "ADS_READY" : "PUBLISH_CHECK";
    }

    public UUID getCompanyId() { return companyId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public UUID getErpProductId() { return erpProductId; }
    public UUID getOwnerUserId() { return ownerUserId; }
    public LocalDate getTargetLaunch() { return targetLaunch; }
    public String getNote() { return note; }
    public C2Gate getC2Status() { return c2Status; }
    public UUID getC2SubmittedBy() { return c2SubmittedBy; }
    public Instant getC2SubmittedAt() { return c2SubmittedAt; }
    public UUID getC2ApprovedBy() { return c2ApprovedBy; }
    public Instant getC2ApprovedAt() { return c2ApprovedAt; }
    public boolean isWebEligible() { return webEligible; }
    public boolean isAdsEligible() { return adsEligible; }
    public String getC3Evidence() { return c3Evidence; }
}
