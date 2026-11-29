package com.company.erp.modules.tasks.domain;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

@Entity
@Table(name = "task_assignments")
@IdClass(TaskAssignment.Key.class)
public class TaskAssignment {

    public static class Key implements Serializable {
        private UUID taskId;
        private UUID userId;

        public Key() {
        }

        public Key(UUID taskId, UUID userId) {
            this.taskId = taskId;
            this.userId = userId;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && java.util.Objects.equals(taskId, k.taskId) && java.util.Objects.equals(userId, k.userId);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(taskId, userId);
        }
    }

    @Id
    @Column(name = "task_id")
    private UUID taskId;

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "assigned_by")
    private UUID assignedBy;

    @Column(name = "assigned_at", nullable = false)
    private Instant assignedAt;

    protected TaskAssignment() {
    }

    public TaskAssignment(UUID companyId, UUID taskId, UUID userId, UUID assignedBy, Instant assignedAt) {
        this.companyId = companyId;
        this.taskId = taskId;
        this.userId = userId;
        this.assignedBy = assignedBy;
        this.assignedAt = assignedAt;
    }

    public UUID getTaskId() { return taskId; }
    public UUID getUserId() { return userId; }
    public UUID getCompanyId() { return companyId; }
}
