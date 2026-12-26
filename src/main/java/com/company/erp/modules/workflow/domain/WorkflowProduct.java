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

    @Column(name = "c3_prepared_by")
    private UUID c3PreparedBy;

    @Column(name = "c3_prepared_at")
    private Instant c3PreparedAt;

    @Column(name = "web_approved_by")
    private UUID webApprovedBy;

    @Column(name = "web_approved_at")
    private Instant webApprovedAt;

    @Column(name = "ads_approved_by")
    private UUID adsApprovedBy;

    @Column(name = "ads_approved_at")
    private Instant adsApprovedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "launch_decision", length = 10)
    private LaunchDecision launchDecision;

    @Column(name = "launch_reason", length = 1000)
    private String launchReason;

    @Column(name = "launch_review_date")
    private LocalDate launchReviewDate;

    @Column(name = "launch_decided_by")
    private UUID launchDecidedBy;

    @Column(name = "launch_decided_at")
    private Instant launchDecidedAt;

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
        c3PreparedBy = null;
        c3PreparedAt = null;
        c3Changed(false, false);
    }

    // ---- C3 Go-Live (F27 tab 06, SYS-06): approval for web and ads, then the launch decision

    public void submitC3(UUID by, Instant now) {
        if (!c2Complete()) throw ErpException.unprocessable("C2_NOT_COMPLETE", "C2 must be complete first");
        c3PreparedBy = by;
        c3PreparedAt = now;
    }

    public void approveWeb(UUID by, Instant now) {
        requirePrepared(by);
        webApprovedBy = by;
        webApprovedAt = now;
    }

    public void approveAds(UUID by, Instant now) {
        requirePrepared(by);
        if (webApprovedAt == null) throw ErpException.unprocessable("ADS_BEFORE_WEB", "Approve the web publish check first");
        adsApprovedBy = by;
        adsApprovedAt = now;
    }

    public void decideLaunch(LaunchDecision decision, String reason, LocalDate reviewDate, UUID by, Instant now) {
        if (decision == LaunchDecision.GO || decision == LaunchDecision.GO_ORGANIC) {
            requirePrepared(by);
            if (webApprovedAt == null) throw ErpException.unprocessable("WEB_APPROVAL_REQUIRED", "The web publish check is not approved yet");
            if (decision == LaunchDecision.GO && adsApprovedAt == null) throw ErpException.unprocessable("ADS_APPROVAL_REQUIRED", "Ads are not approved yet");
        }
        launchDecision = decision;
        launchReason = reason.trim();
        launchReviewDate = decision == LaunchDecision.HOLD ? reviewDate : null;
        launchDecidedBy = by;
        launchDecidedAt = now;
        refreshEligibility();
    }

    /** An item changed: approvals it no longer supports fall, and a GO goes back to selling without ads or to no decision. */
    public void c3Changed(boolean webComplete, boolean adsComplete) {
        if (!adsComplete) {
            adsApprovedBy = null;
            adsApprovedAt = null;
            if (launchDecision == LaunchDecision.GO) launchDecision = LaunchDecision.GO_ORGANIC;
        }
        if (!webComplete) {
            webApprovedBy = null;
            webApprovedAt = null;
            if (launchDecision == LaunchDecision.GO_ORGANIC) {
                launchDecision = null;
                launchReason = null;
                launchDecidedBy = null;
                launchDecidedAt = null;
            }
        }
        refreshEligibility();
    }

    private void refreshEligibility() {
        adsEligible = launchDecision == LaunchDecision.GO;
        webEligible = adsEligible || launchDecision == LaunchDecision.GO_ORGANIC;
    }

    private void requirePrepared(UUID approver) {
        if (c3PreparedAt == null) throw ErpException.unprocessable("C3_NOT_SUBMITTED", "Somebody has to submit the Go-Live check first");
        if (approver.equals(c3PreparedBy)) throw ErpException.forbidden("SELF_APPROVAL_FORBIDDEN", "The person who submitted the Go-Live check cannot approve it");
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
    public UUID getC3PreparedBy() { return c3PreparedBy; }
    public Instant getC3PreparedAt() { return c3PreparedAt; }
    public UUID getWebApprovedBy() { return webApprovedBy; }
    public Instant getWebApprovedAt() { return webApprovedAt; }
    public UUID getAdsApprovedBy() { return adsApprovedBy; }
    public Instant getAdsApprovedAt() { return adsApprovedAt; }
    public LaunchDecision getLaunchDecision() { return launchDecision; }
    public String getLaunchReason() { return launchReason; }
    public LocalDate getLaunchReviewDate() { return launchReviewDate; }
    public UUID getLaunchDecidedBy() { return launchDecidedBy; }
    public Instant getLaunchDecidedAt() { return launchDecidedAt; }
}
