package com.company.erp.modules.tasks.domain;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/** {@code taskId} cannot be completed before {@code dependsOnId} is done (or cancelled). */
@Entity
@Table(name = "task_dependencies")
@IdClass(TaskDependency.Key.class)
public class TaskDependency {

    public static class Key implements Serializable {
        private UUID taskId;
        private UUID dependsOnId;

        public Key() {
        }

        public Key(UUID taskId, UUID dependsOnId) {
            this.taskId = taskId;
            this.dependsOnId = dependsOnId;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && java.util.Objects.equals(taskId, k.taskId) && java.util.Objects.equals(dependsOnId, k.dependsOnId);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(taskId, dependsOnId);
        }
    }

    @Id
    @Column(name = "task_id")
    private UUID taskId;

    @Id
    @Column(name = "depends_on_id")
    private UUID dependsOnId;

    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected TaskDependency() {
    }

    public TaskDependency(UUID companyId, UUID taskId, UUID dependsOnId, Instant createdAt) {
        this.companyId = companyId;
        this.taskId = taskId;
        this.dependsOnId = dependsOnId;
        this.createdAt = createdAt;
    }

    public UUID getTaskId() { return taskId; }
    public UUID getDependsOnId() { return dependsOnId; }
}
