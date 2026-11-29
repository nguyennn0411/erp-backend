package com.company.erp.modules.tasks.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "tasks")
public class Task extends BaseEntity {

    public enum Status { TODO, IN_PROGRESS, IN_REVIEW, DONE, CANCELLED }

    public enum Priority { LOW, MEDIUM, HIGH, URGENT }

    /**
     * Allowed transitions. Work transitions (assignees and managers): TODO ↔ IN_PROGRESS ↔ IN_REVIEW.
     * Control transitions (project managers only): IN_REVIEW → DONE, any open → CANCELLED, DONE/CANCELLED → reopen.
     */
    public static final Map<Status, Set<Status>> WORK_TRANSITIONS = Map.of(
            Status.TODO, Set.of(Status.IN_PROGRESS),
            Status.IN_PROGRESS, Set.of(Status.TODO, Status.IN_REVIEW),
            Status.IN_REVIEW, Set.of(Status.IN_PROGRESS),
            Status.DONE, Set.of(),
            Status.CANCELLED, Set.of());

    public static final Map<Status, Set<Status>> MANAGER_TRANSITIONS = Map.of(
            Status.TODO, Set.of(Status.IN_PROGRESS, Status.CANCELLED, Status.DONE),
            Status.IN_PROGRESS, Set.of(Status.TODO, Status.IN_REVIEW, Status.DONE, Status.CANCELLED),
            Status.IN_REVIEW, Set.of(Status.IN_PROGRESS, Status.DONE, Status.CANCELLED),
            Status.DONE, Set.of(Status.IN_PROGRESS),
            Status.CANCELLED, Set.of(Status.TODO));

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    @Column(name = "parent_id", updatable = false)
    private UUID parentId;

    @Column(nullable = false, updatable = false)
    private int number;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(length = 20000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.TODO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Priority priority = Priority.MEDIUM;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "estimate_hours", precision = 6, scale = 2)
    private BigDecimal estimateHours;

    @Column(nullable = false)
    private int position;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected Task() {
    }

    public Task(UUID companyId, UUID projectId, UUID parentId, int number, UUID createdBy) {
        this.companyId = companyId;
        this.projectId = projectId;
        this.parentId = parentId;
        this.number = number;
        this.createdBy = createdBy;
    }

    public void update(String title, String description, Priority priority, LocalDate startDate, LocalDate dueDate,
            BigDecimal estimateHours) {
        this.title = title.trim();
        this.description = description == null || description.isBlank() ? null : description;
        if (priority != null) this.priority = priority;
        this.startDate = startDate;
        this.dueDate = dueDate;
        this.estimateHours = estimateHours;
    }

    public static boolean allowed(Status from, Status to, boolean manager) {
        if (from == to) return true;
        return (manager ? MANAGER_TRANSITIONS : WORK_TRANSITIONS).getOrDefault(from, Set.of()).contains(to);
    }

    public void moveTo(Status to, Instant now) {
        this.status = to;
        this.completedAt = to == Status.DONE ? now : null;
    }

    public void setPosition(int position) {
        this.position = position;
    }

    public boolean isOpen() {
        return status != Status.DONE && status != Status.CANCELLED;
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getProjectId() { return projectId; }
    public UUID getParentId() { return parentId; }
    public int getNumber() { return number; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public Status getStatus() { return status; }
    public Priority getPriority() { return priority; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getDueDate() { return dueDate; }
    public BigDecimal getEstimateHours() { return estimateHours; }
    public int getPosition() { return position; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCompletedAt() { return completedAt; }
}
