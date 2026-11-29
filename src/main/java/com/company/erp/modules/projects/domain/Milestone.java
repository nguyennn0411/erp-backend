package com.company.erp.modules.projects.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "project_milestones")
public class Milestone extends BaseEntity {

    public enum Status { OPEN, DONE }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 2000)
    private String description;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.OPEN;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected Milestone() {
    }

    public Milestone(UUID companyId, UUID projectId) {
        this.companyId = companyId;
        this.projectId = projectId;
    }

    public void update(String name, String description, LocalDate dueDate, Status status, Instant now) {
        this.name = name.trim();
        this.description = description == null || description.isBlank() ? null : description.trim();
        this.dueDate = dueDate;
        if (status != null && status != this.status) {
            this.status = status;
            this.completedAt = status == Status.DONE ? now : null;
        }
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getProjectId() { return projectId; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public LocalDate getDueDate() { return dueDate; }
    public Status getStatus() { return status; }
    public Instant getCompletedAt() { return completedAt; }
}
