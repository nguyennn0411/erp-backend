package com.company.erp.modules.projects.domain;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "projects")
public class Project extends BaseEntity {

    public enum Status { PLANNING, ACTIVE, ON_HOLD, COMPLETED, CANCELLED }

    public enum Priority { LOW, MEDIUM, HIGH, URGENT }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 20, updatable = false)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 5000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PLANNING;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Priority priority = Priority.MEDIUM;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "department_id")
    private UUID departmentId;

    @Column(name = "owner_user_id", nullable = false)
    private UUID ownerUserId;

    @Column(name = "task_total", nullable = false, insertable = false, updatable = false)
    private int taskTotal;

    @Column(name = "task_done", nullable = false, insertable = false, updatable = false)
    private int taskDone;

    protected Project() {
    }

    public Project(UUID companyId, String code, UUID ownerUserId) {
        this.companyId = companyId;
        this.code = code.trim().toUpperCase();
        this.ownerUserId = ownerUserId;
    }

    public void update(String name, String description, Status status, Priority priority, LocalDate startDate,
            LocalDate dueDate, UUID departmentId, UUID ownerUserId) {
        this.name = name.trim();
        this.description = description == null || description.isBlank() ? null : description.trim();
        if (status != null) this.status = status;
        if (priority != null) this.priority = priority;
        this.startDate = startDate;
        this.dueDate = dueDate;
        this.departmentId = departmentId;
        if (ownerUserId != null) this.ownerUserId = ownerUserId;
    }

    public boolean isClosed() {
        return status == Status.COMPLETED || status == Status.CANCELLED;
    }

    public UUID getCompanyId() { return companyId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public Status getStatus() { return status; }
    public Priority getPriority() { return priority; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getDueDate() { return dueDate; }
    public UUID getDepartmentId() { return departmentId; }
    public UUID getOwnerUserId() { return ownerUserId; }
    public int getTaskTotal() { return taskTotal; }
    public int getTaskDone() { return taskDone; }
}
