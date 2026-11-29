package com.company.erp.modules.organization.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "positions")
public class Position extends BaseEntity {

    public enum Status { ACTIVE, INACTIVE }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "department_id")
    private UUID departmentId;

    @Column(nullable = false, length = 50)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    private Short level;

    @Column(length = 1000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    protected Position() {
    }

    public Position(UUID companyId) {
        this.companyId = companyId;
    }

    public void update(String code, String name, UUID departmentId, Short level, String description, Status status) {
        this.code = code.trim().toUpperCase();
        this.name = name.trim();
        this.departmentId = departmentId;
        this.level = level;
        this.description = description == null || description.isBlank() ? null : description.trim();
        if (status != null) this.status = status;
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getDepartmentId() { return departmentId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public Short getLevel() { return level; }
    public String getDescription() { return description; }
    public Status getStatus() { return status; }
}
