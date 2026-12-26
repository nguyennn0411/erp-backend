package com.company.erp.modules.workflow.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** State of a task after an action. Append-only; the ids give the order. */
@Entity
@Table(name = "wf_task_events")
public class TaskEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "task_id", nullable = false, updatable = false)
    private UUID taskId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, updatable = false, length = 20)
    private TaskStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "blocked_kind", updatable = false, length = 10)
    private BlockedKind blockedKind;

    @Column(name = "assignee_id", nullable = false, updatable = false)
    private UUID assigneeId;

    @Column(name = "at", nullable = false, updatable = false)
    private Instant at;

    protected TaskEvent() {
    }

    public TaskEvent(WorkflowTask t, Instant at) {
        this(t.getCompanyId(), t.getId(), t.getStatus(), t.getBlockedKind(), t.getAssigneeId(), at);
    }

    public TaskEvent(UUID companyId, UUID taskId, TaskStatus status, BlockedKind blockedKind, UUID assigneeId, Instant at) {
        this.companyId = companyId;
        this.taskId = taskId;
        this.status = status;
        this.blockedKind = blockedKind;
        this.assigneeId = assigneeId;
        this.at = at;
    }

    public UUID getTaskId() { return taskId; }
    public TaskStatus getStatus() { return status; }
    public BlockedKind getBlockedKind() { return blockedKind; }
    public UUID getAssigneeId() { return assigneeId; }
    public Instant getAt() { return at; }
}
