package com.company.erp.modules.leave.domain;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "leave_types")
public class LeaveType extends BaseEntity {

    public enum Status { ACTIVE, INACTIVE }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 50)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(nullable = false)
    private boolean paid;

    @Column(name = "annual_quota", precision = 5, scale = 1)
    private BigDecimal annualQuota;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    protected LeaveType() {
    }

    public LeaveType(UUID companyId, String code, String name, boolean paid, BigDecimal annualQuota) {
        this.companyId = companyId;
        update(code, name, paid, annualQuota, Status.ACTIVE);
    }

    public void update(String code, String name, boolean paid, BigDecimal annualQuota, Status status) {
        this.code = code.trim().toUpperCase();
        this.name = name.trim();
        this.paid = paid;
        this.annualQuota = annualQuota;
        if (status != null) this.status = status;
    }

    public UUID getCompanyId() { return companyId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public boolean isPaid() { return paid; }
    public BigDecimal getAnnualQuota() { return annualQuota; }
    public Status getStatus() { return status; }
}
