package com.company.erp.modules.workflow.domain;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.persistence.BaseEntity;

/** An error found in an output (F28): repaired by its owner, closed only by somebody else's recheck. */
@Entity
@Table(name = "wf_issues")
public class Issue extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "number", nullable = false, updatable = false)
    private String number;

    @Column(name = "task_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(name = "handoff_id", updatable = false)
    private UUID handoffId;

    @Column(name = "qc_log_id", updatable = false)
    private UUID qcLogId;

    @Column(name = "asset", updatable = false)
    private String asset;

    @Enumerated(EnumType.STRING)
    @Column(name = "detected_at", nullable = false, updatable = false)
    private DetectedAt detectedAt;

    @Column(name = "detected_by", nullable = false, updatable = false)
    private UUID detectedBy;

    @Column(name = "detected_on", nullable = false, updatable = false)
    private LocalDate detectedOn;

    @Enumerated(EnumType.STRING)
    @Column(name = "error_code", nullable = false, updatable = false)
    private ErrorCode errorCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, updatable = false)
    private Severity severity;

    @Column(name = "description", nullable = false, updatable = false)
    private String description;

    @Column(name = "root_cause")
    private String rootCause;

    @Column(name = "repair_action")
    private String repairAction;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "escalation", nullable = false)
    private Escalation escalation = Escalation.NONE;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private IssueStatus status = IssueStatus.OPEN;

    @Column(name = "recheck_by")
    private UUID recheckBy;

    @Column(name = "recheck_on")
    private LocalDate recheckOn;

    @Column(name = "recheck_result")
    private String recheckResult;

    @Column(name = "closed_on")
    private LocalDate closedOn;

    @Column(name = "note")
    private String note;

    protected Issue() {
    }

    public Issue(String number, WorkflowTask task, UUID handoffId, UUID qcLogId, String asset, DetectedAt at, UUID by, LocalDate on, ErrorCode code,
            Severity severity, String description, UUID ownerId, LocalDate dueDate) {
        this.companyId = task.getCompanyId();
        this.number = number;
        this.taskId = task.getId();
        this.handoffId = handoffId;
        this.qcLogId = qcLogId;
        this.asset = asset == null || asset.isBlank() ? null : asset.trim();
        this.detectedAt = at;
        this.detectedBy = by;
        this.detectedOn = on;
        this.errorCode = code;
        this.severity = severity;
        this.description = description.trim();
        // a critical error is always reported to a leader
        if (severity == Severity.CRITICAL) this.escalation = Escalation.LEADER;
        assign(ownerId, dueDate);
    }

    public void assign(UUID ownerId, LocalDate dueDate) {
        requireOpen();
        if (dueDate.isBefore(detectedOn)) throw ErpException.badRequest("DUE_BEFORE_DETECTED", "The due date is before the day the issue was found");
        this.ownerId = ownerId;
        this.dueDate = dueDate;
    }

    public void startRepair() {
        if (status != IssueStatus.OPEN && status != IssueStatus.ESCALATED) throw invalid();
        status = IssueStatus.IN_REPAIR;
    }

    public void repaired(String rootCause, String repairAction) {
        if (status == IssueStatus.READY_FOR_RECHECK) throw invalid();
        requireOpen();
        this.rootCause = rootCause.trim();
        this.repairAction = repairAction.trim();
        status = IssueStatus.READY_FOR_RECHECK;
    }

    public void recheck(boolean passed, UUID by, LocalDate on, String note) {
        if (status != IssueStatus.READY_FOR_RECHECK) throw ErpException.unprocessable("NOT_REPAIRED", "The owner has not reported the repair yet");
        recheckBy = by;
        recheckOn = on;
        recheckResult = passed ? "PASS" : "FAIL";
        if (note != null && !note.isBlank()) addNote(note);
        status = passed ? IssueStatus.CLOSED : IssueStatus.IN_REPAIR;
        if (passed) closedOn = on;
    }

    public void escalate(Escalation level, String reason) {
        requireOpen();
        if (level.ordinal() <= escalation.ordinal() && status == IssueStatus.ESCALATED || level == Escalation.NONE) throw invalid();
        if (level.ordinal() > escalation.ordinal()) escalation = level;
        addNote(reason);
        status = IssueStatus.ESCALATED;
    }

    public void wontFix(String reason, LocalDate on) {
        requireOpen();
        if (severity == Severity.CRITICAL) throw ErpException.unprocessable("CRITICAL_WONT_FIX", "A critical issue has to be fixed");
        addNote(reason);
        status = IssueStatus.WONT_FIX;
        closedOn = on;
    }

    private void addNote(String text) {
        note = note == null ? text.trim() : note + "\n" + text.trim();
        if (note.length() > 2000) note = note.substring(note.length() - 2000);
    }

    private void requireOpen() {
        if (!status.open()) throw invalid();
    }

    private ErpException invalid() {
        return ErpException.unprocessable("INVALID_STATUS", "Not possible while the issue is " + status.name().toLowerCase());
    }

    public UUID getCompanyId() { return companyId; }
    public String getNumber() { return number; }
    public UUID getTaskId() { return taskId; }
    public UUID getHandoffId() { return handoffId; }
    public UUID getQcLogId() { return qcLogId; }
    public String getAsset() { return asset; }
    public DetectedAt getDetectedAt() { return detectedAt; }
    public UUID getDetectedBy() { return detectedBy; }
    public LocalDate getDetectedOn() { return detectedOn; }
    public ErrorCode getErrorCode() { return errorCode; }
    public Severity getSeverity() { return severity; }
    public String getDescription() { return description; }
    public String getRootCause() { return rootCause; }
    public String getRepairAction() { return repairAction; }
    public UUID getOwnerId() { return ownerId; }
    public LocalDate getDueDate() { return dueDate; }
    public Escalation getEscalation() { return escalation; }
    public IssueStatus getStatus() { return status; }
    public UUID getRecheckBy() { return recheckBy; }
    public LocalDate getRecheckOn() { return recheckOn; }
    public String getRecheckResult() { return recheckResult; }
    public LocalDate getClosedOn() { return closedOn; }
    public String getNote() { return note; }
}
