package com.company.erp.modules.inventory.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "warehouses")
public class Warehouse extends BaseEntity {

    public enum Status { ACTIVE, INACTIVE }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 30)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "branch_id")
    private UUID branchId;

    @Column(length = 500)
    private String address;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    /** Policy: may an outbound movement take on-hand below zero (or below the reserved quantity)? */
    @Column(name = "allow_negative", nullable = false)
    private boolean allowNegative;

    protected Warehouse() {
    }

    public Warehouse(UUID companyId, String code, String name) {
        this.companyId = companyId;
        this.code = code.trim().toUpperCase();
        this.name = name.trim();
    }

    public void configure(String code, String name, UUID branchId, String address, Status status, boolean allowNegative) {
        this.code = code.trim().toUpperCase();
        this.name = name.trim();
        this.branchId = branchId;
        this.address = address == null || address.isBlank() ? null : address.trim();
        if (status != null) this.status = status;
        this.allowNegative = allowNegative;
    }

    public boolean isActive() { return status == Status.ACTIVE; }
    public UUID getCompanyId() { return companyId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public UUID getBranchId() { return branchId; }
    public String getAddress() { return address; }
    public Status getStatus() { return status; }
    public boolean isAllowNegative() { return allowNegative; }
}
