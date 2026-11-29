package com.company.erp.modules.organization.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "departments")
public class Department extends BaseEntity {

    public enum Status { ACTIVE, INACTIVE }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "parent_id")
    private UUID parentId;

    @Column(name = "branch_id")
    private UUID branchId;

    @Column(nullable = false, length = 50)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 1000)
    private String description;

    @Column(name = "manager_user_id")
    private UUID managerUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    protected Department() {
    }

    public Department(UUID companyId) {
        this.companyId = companyId;
    }

    public void update(String code, String name, String description, UUID parentId, UUID branchId, UUID managerUserId,
            Status status) {
        this.code = code.trim().toUpperCase();
        this.name = name.trim();
        this.description = description == null || description.isBlank() ? null : description.trim();
        this.parentId = parentId;
        this.branchId = branchId;
        this.managerUserId = managerUserId;
        if (status != null) this.status = status;
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getParentId() { return parentId; }
    public UUID getBranchId() { return branchId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public UUID getManagerUserId() { return managerUserId; }
    public Status getStatus() { return status; }
}
