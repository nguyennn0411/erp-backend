package com.company.erp.modules.tasks.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.Immutable;

/** Append-only task history entry (created, status changed, assigned, commented, ...). */
@Entity
@Immutable
@Table(name = "task_activities")
public class TaskActivity {

    @Id
    private UUID id;

    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "task_id", nullable = false)
    private UUID taskId;

    @Column(name = "actor_id")
    private UUID actorId;

    @Column(nullable = false, length = 40)
    private String type;

    @Column(nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String details;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected TaskActivity() {
    }

    public TaskActivity(UUID companyId, UUID taskId, UUID actorId, String type, String detailsJson, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.companyId = companyId;
        this.taskId = taskId;
        this.actorId = actorId;
        this.type = type;
        this.details = detailsJson;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getTaskId() { return taskId; }
    public UUID getActorId() { return actorId; }
    public String getType() { return type; }
    public String getDetails() { return details; }
    public Instant getCreatedAt() { return createdAt; }
}
