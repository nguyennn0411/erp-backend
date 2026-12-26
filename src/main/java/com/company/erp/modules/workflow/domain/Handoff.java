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

/** One approved output handed from a department to a receiver in another one (SYS-05). Each attempt is its own row. */
@Entity
@Table(name = "wf_handoffs")
public class Handoff extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "number", nullable = false, updatable = false)
    private String number;

    @Column(name = "task_id", nullable = false, updatable = false)
    private UUID taskId;

    @Enumerated(EnumType.STRING)
    @Column(name = "code", nullable = false, updatable = false)
    private HandoffCode code;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_department", nullable = false, updatable = false)
    private Department fromDepartment;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_department", nullable = false, updatable = false)
    private Department toDepartment;

    @Column(name = "sender_id", nullable = false, updatable = false)
    private UUID senderId;

    @Column(name = "receiver_id", nullable = false, updatable = false)
    private UUID receiverId;

    @Column(name = "attempt", nullable = false, updatable = false)
    private int attempt;

    @Column(name = "version_ref", nullable = false, updatable = false)
    private String versionRef;

    @Column(name = "link", nullable = false, updatable = false)
    private String link;

    @Column(name = "quantity", nullable = false, updatable = false)
    private String quantity;

    @Column(name = "limitations", nullable = false, updatable = false)
    private String limitations;

    @Column(name = "due_date", nullable = false, updatable = false)
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private HandoffStatus status = HandoffStatus.SENT;

    @Column(name = "comments")
    private String comments;

    @Column(name = "qc_log_id")
    private UUID qcLogId;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    protected Handoff() {
    }

    public Handoff(String number, WorkflowTask task, HandoffCode code, Department to, UUID senderId, UUID receiverId, int attempt, String link,
            String quantity, String limitations, LocalDate dueDate, Instant now) {
        this.companyId = task.getCompanyId();
        this.number = number;
        this.taskId = task.getId();
        this.code = code;
        this.fromDepartment = task.getDepartment();
        this.toDepartment = to;
        this.senderId = senderId;
        this.receiverId = receiverId;
        this.attempt = attempt;
        this.versionRef = task.getOutputVersion();
        this.link = link.trim();
        this.quantity = quantity.trim();
        this.limitations = limitations.trim();
        this.dueDate = dueDate;
        this.sentAt = now;
    }

    public void decide(boolean accepted, String comments, UUID qcLogId, Instant now) {
        if (status != HandoffStatus.SENT) throw ErpException.unprocessable("INVALID_STATUS", "The hand-off is no longer waiting for receipt");
        this.status = accepted ? HandoffStatus.ACCEPTED : HandoffStatus.RETURNED;
        this.comments = comments == null || comments.isBlank() ? null : comments.trim();
        this.qcLogId = qcLogId;
        this.decidedAt = now;
    }

    /** The output goes back for repair: what was sent or accepted no longer counts. */
    public void supersede() {
        if (status == HandoffStatus.SENT || status == HandoffStatus.ACCEPTED) status = HandoffStatus.SUPERSEDED;
    }

    public void withdraw() {
        if (status != HandoffStatus.SENT && !needsResend()) throw ErpException.unprocessable("INVALID_STATUS", "Nothing to withdraw");
        status = HandoffStatus.WITHDRAWN;
    }

    public boolean needsResend() {
        return status == HandoffStatus.RETURNED || status == HandoffStatus.SUPERSEDED;
    }

    public UUID getCompanyId() { return companyId; }
    public String getNumber() { return number; }
    public UUID getTaskId() { return taskId; }
    public HandoffCode getCode() { return code; }
    public Department getFromDepartment() { return fromDepartment; }
    public Department getToDepartment() { return toDepartment; }
    public UUID getSenderId() { return senderId; }
    public UUID getReceiverId() { return receiverId; }
    public int getAttempt() { return attempt; }
    public String getVersionRef() { return versionRef; }
    public String getLink() { return link; }
    public String getQuantity() { return quantity; }
    public String getLimitations() { return limitations; }
    public LocalDate getDueDate() { return dueDate; }
    public HandoffStatus getStatus() { return status; }
    public String getComments() { return comments; }
    public UUID getQcLogId() { return qcLogId; }
    public Instant getSentAt() { return sentAt; }
    public Instant getDecidedAt() { return decidedAt; }
}
