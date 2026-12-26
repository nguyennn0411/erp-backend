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

/** Task of the operations workflow (F26 tab 01): TODO → IN_PROGRESS → QC_PENDING → APPROVED → DONE, with REVISION and BLOCKED. */
@Entity
@Table(name = "wf_tasks")
public class WorkflowTask extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "number", nullable = false, updatable = false, length = 30)
    private String number;

    @Column(name = "product_id")
    private UUID productId;

    @Enumerated(EnumType.STRING)
    @Column(name = "department", nullable = false, updatable = false, length = 10)
    private Department department;

    @Column(name = "name", nullable = false, length = 300)
    private String name;

    @Column(name = "sop_ref", nullable = false, length = 100)
    private String sopRef;

    @Column(name = "task_type", nullable = false, length = 30)
    private String taskType;

    @Column(name = "priority", nullable = false, length = 2)
    private String priority;

    @Column(name = "assignee_id", nullable = false)
    private UUID assigneeId;

    @Column(name = "reviewer_id", nullable = false)
    private UUID reviewerId;

    @Column(name = "approver_id")
    private UUID approverId;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "deadline", nullable = false)
    private LocalDate deadline;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TaskStatus status = TaskStatus.TODO;

    @Column(name = "depends_on_id")
    private UUID dependsOnId;

    /** ID in the F26 sheet it was imported from. */
    @Column(name = "external_ref", length = 60)
    private String externalRef;

    @Enumerated(EnumType.STRING)
    @Column(name = "blocked_kind", length = 10)
    private BlockedKind blockedKind;

    @Column(name = "blocked_reason", length = 1000)
    private String blockedReason;

    @Enumerated(EnumType.STRING)
    @Column(name = "blocked_from", length = 20)
    private TaskStatus blockedFrom;

    @Column(name = "output_link", length = 1000)
    private String outputLink;

    @Column(name = "output_version", length = 20)
    private String outputVersion;

    @Column(name = "qc_result", nullable = false, length = 10)
    private String qcResult = "PENDING";

    @Column(name = "revision_count", nullable = false)
    private int revisionCount;

    @Column(name = "completed_on")
    private LocalDate completedOn;

    @Column(name = "notes", length = 2000)
    private String notes;

    protected WorkflowTask() {
    }

    public WorkflowTask(UUID companyId, String number, Department department, UUID productId) {
        this.companyId = companyId;
        this.number = number;
        this.department = department;
        this.productId = productId;
    }

    public void edit(String name, String sopRef, String taskType, String priority, UUID assigneeId, UUID reviewerId, UUID approverId,
            LocalDate startDate, LocalDate deadline, UUID dependsOnId, String notes) {
        this.name = name.trim();
        this.sopRef = sopRef.trim();
        this.taskType = taskType;
        this.priority = priority;
        this.assigneeId = assigneeId;
        this.reviewerId = reviewerId;
        this.approverId = approverId;
        this.startDate = startDate;
        this.deadline = deadline;
        this.dependsOnId = dependsOnId;
        this.notes = notes == null || notes.isBlank() ? null : notes.trim();
    }

    public void importedAs(String ref) {
        this.externalRef = ref;
    }

    public String getExternalRef() { return externalRef; }

    public void start() {
        require(TaskStatus.TODO);
        status = TaskStatus.IN_PROGRESS;
    }

    /** Work (or rework) finished: the output goes to QC, any earlier verdict no longer counts. */
    public void submit(String link, String version) {
        if (status != TaskStatus.IN_PROGRESS && status != TaskStatus.REVISION) throw invalid();
        outputLink = link.trim();
        outputVersion = version.trim();
        qcResult = "PENDING";
        status = TaskStatus.QC_PENDING;
    }

    public void qcPassed() {
        require(TaskStatus.QC_PENDING);
        qcResult = "PASS";
    }

    public void sentBack(boolean qcFailed) {
        if (status != TaskStatus.QC_PENDING && status != TaskStatus.APPROVED) throw invalid();
        qcResult = qcFailed ? "FAIL" : "PENDING";
        status = TaskStatus.REVISION;
        revisionCount++;
    }

    public void approved(UUID by) {
        require(TaskStatus.QC_PENDING);
        if (!"PASS".equals(qcResult)) throw ErpException.unprocessable("NO_QC_PASS", "The output has not passed QC yet");
        approverId = by;
        status = TaskStatus.APPROVED;
    }

    public void done(LocalDate on) {
        require(TaskStatus.APPROVED);
        status = TaskStatus.DONE;
        completedOn = on;
    }

    public void block(BlockedKind kind, String reason) {
        if (status == TaskStatus.BLOCKED || !status.active()) throw invalid();
        // an output already in QC is withdrawn: after unblocking it has to be submitted again
        blockedFrom = status == TaskStatus.QC_PENDING ? TaskStatus.IN_PROGRESS : status;
        if (status == TaskStatus.QC_PENDING) qcResult = "PENDING";
        blockedKind = kind;
        blockedReason = reason.trim();
        status = TaskStatus.BLOCKED;
    }

    public void unblock() {
        require(TaskStatus.BLOCKED);
        status = blockedFrom == null ? TaskStatus.TODO : blockedFrom;
        blockedKind = null;
        blockedReason = null;
        blockedFrom = null;
    }

    public void cancel(String reason) {
        if (status == TaskStatus.DONE || status == TaskStatus.CANCELLED) throw invalid();
        status = TaskStatus.CANCELLED;
        blockedKind = null;
        blockedReason = null;
        blockedFrom = null;
        notes = (notes == null ? "" : notes + "\n") + reason.trim();
        if (notes.length() > 2000) notes = notes.substring(notes.length() - 2000);
    }

    private void require(TaskStatus expected) {
        if (status != expected) throw invalid();
    }

    private ErpException invalid() {
        return ErpException.unprocessable("INVALID_STATUS", "Not possible while the task is " + status.name().toLowerCase());
    }

    public UUID getCompanyId() { return companyId; }
    public String getNumber() { return number; }
    public UUID getProductId() { return productId; }
    public Department getDepartment() { return department; }
    public String getName() { return name; }
    public String getSopRef() { return sopRef; }
    public String getTaskType() { return taskType; }
    public String getPriority() { return priority; }
    public UUID getAssigneeId() { return assigneeId; }
    public UUID getReviewerId() { return reviewerId; }
    public UUID getApproverId() { return approverId; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getDeadline() { return deadline; }
    public TaskStatus getStatus() { return status; }
    public UUID getDependsOnId() { return dependsOnId; }
    public BlockedKind getBlockedKind() { return blockedKind; }
    public String getBlockedReason() { return blockedReason; }
    public TaskStatus getBlockedFrom() { return blockedFrom; }
    public String getOutputLink() { return outputLink; }
    public String getOutputVersion() { return outputVersion; }
    public String getQcResult() { return qcResult; }
    public int getRevisionCount() { return revisionCount; }
    public LocalDate getCompletedOn() { return completedOn; }
    public String getNotes() { return notes; }
}
