package com.company.erp.modules.workflow.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One check or decision on a task output (F27). Append-only; the result is derived from the error counts. */
@Entity
@Table(name = "wf_qc_logs")
public class QcLog {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "number", nullable = false, updatable = false, length = 30)
    private String number;

    @Column(name = "task_id", nullable = false, updatable = false)
    private UUID taskId;

    @Enumerated(EnumType.STRING)
    @Column(name = "level", nullable = false, length = 20)
    private QcLevel level;

    @Column(name = "attempt", nullable = false, updatable = false)
    private int attempt;

    @Column(name = "version_ref", nullable = false, updatable = false, length = 20)
    private String versionRef;

    @Column(name = "performer_id", nullable = false, updatable = false)
    private UUID performerId;

    @Column(name = "reviewer_id", nullable = false, updatable = false)
    private UUID reviewerId;

    @Column(name = "checklist", length = 200)
    private String checklist;

    @Column(name = "critical", nullable = false, updatable = false)
    private int critical;

    @Column(name = "major", nullable = false, updatable = false)
    private int major;

    @Column(name = "minor", nullable = false, updatable = false)
    private int minor;

    @Enumerated(EnumType.STRING)
    @Column(name = "result", nullable = false, length = 20)
    private QcResult result;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", length = 20)
    private Decision decision;

    @Column(name = "comments", length = 2000)
    private String comments;

    @Column(name = "evidence", length = 1000)
    private String evidence;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected QcLog() {
    }

    public QcLog(String number, WorkflowTask task, QcLevel level, int attempt, UUID reviewerId, int critical, int major, int minor,
            Decision decision, String checklist, String comments, String evidence, Instant now) {
        this.companyId = task.getCompanyId();
        this.number = number;
        this.taskId = task.getId();
        this.level = level;
        this.attempt = attempt;
        this.versionRef = task.getOutputVersion();
        this.performerId = task.getAssigneeId();
        this.reviewerId = reviewerId;
        this.critical = critical;
        this.major = major;
        this.minor = minor;
        this.result = QcResult.of(critical, major, minor);
        this.decision = decision;
        this.checklist = blank(checklist);
        this.comments = blank(comments);
        this.evidence = blank(evidence);
        this.createdAt = now;
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public UUID getId() { return id; }
    public UUID getCompanyId() { return companyId; }
    public String getNumber() { return number; }
    public UUID getTaskId() { return taskId; }
    public QcLevel getLevel() { return level; }
    public int getAttempt() { return attempt; }
    public String getVersionRef() { return versionRef; }
    public UUID getPerformerId() { return performerId; }
    public UUID getReviewerId() { return reviewerId; }
    public String getChecklist() { return checklist; }
    public int getCritical() { return critical; }
    public int getMajor() { return major; }
    public int getMinor() { return minor; }
    public QcResult getResult() { return result; }
    public Decision getDecision() { return decision; }
    public String getComments() { return comments; }
    public String getEvidence() { return evidence; }
    public Instant getCreatedAt() { return createdAt; }
}
