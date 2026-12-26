package com.company.erp.modules.workflow.domain;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** What a change means for one department: work to do, or why there is none. */
@Entity
@Table(name = "wf_change_parties")
public class ChangeParty extends BaseEntity {

    @Column(name = "change_id", nullable = false, updatable = false)
    private UUID changeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "department", nullable = false, updatable = false)
    private Department department;

    @Enumerated(EnumType.STRING)
    @Column(name = "impact", nullable = false, updatable = false)
    private ChangeImpact impact;

    @Column(name = "note", nullable = false, updatable = false)
    private String note;

    @Column(name = "assignee_id", updatable = false)
    private UUID assigneeId;

    @Column(name = "deadline", updatable = false)
    private LocalDate deadline;

    @Column(name = "task_id")
    private UUID taskId;

    protected ChangeParty() {
    }

    public ChangeParty(UUID changeId, Department department, ChangeImpact impact, String note, UUID assigneeId, LocalDate deadline) {
        this.changeId = changeId;
        this.department = department;
        this.impact = impact;
        this.note = note.trim();
        this.assigneeId = impact == ChangeImpact.NO ? null : assigneeId;
        this.deadline = impact == ChangeImpact.NO ? null : deadline;
    }

    public void assigned(UUID taskId) {
        this.taskId = taskId;
    }

    public UUID getChangeId() { return changeId; }
    public Department getDepartment() { return department; }
    public ChangeImpact getImpact() { return impact; }
    public String getNote() { return note; }
    public UUID getAssigneeId() { return assigneeId; }
    public LocalDate getDeadline() { return deadline; }
    public UUID getTaskId() { return taskId; }
}
