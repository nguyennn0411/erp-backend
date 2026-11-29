package com.company.erp.modules.payroll.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** Current salary terms of an employee. Only accessible with payroll permissions. */
@Entity
@Table(name = "employee_compensations")
public class Compensation extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "base_salary", nullable = false, precision = 19, scale = 2)
    private BigDecimal baseSalary;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal allowance;

    @Column(name = "non_taxable_allowance", nullable = false, precision = 19, scale = 2)
    private BigDecimal nonTaxableAllowance;

    @Column(name = "insurance_salary", precision = 19, scale = 2)
    private BigDecimal insuranceSalary;

    @Column(nullable = false)
    private short dependents;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    protected Compensation() {
    }

    public Compensation(UUID companyId, UUID employeeId) {
        this.companyId = companyId;
        this.employeeId = employeeId;
    }

    public void update(BigDecimal baseSalary, BigDecimal allowance, BigDecimal nonTaxableAllowance, BigDecimal insuranceSalary,
            int dependents, LocalDate effectiveFrom) {
        this.baseSalary = baseSalary;
        this.allowance = allowance;
        this.nonTaxableAllowance = nonTaxableAllowance;
        this.insuranceSalary = insuranceSalary;
        this.dependents = (short) dependents;
        this.effectiveFrom = effectiveFrom;
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getEmployeeId() { return employeeId; }
    public BigDecimal getBaseSalary() { return baseSalary; }
    public BigDecimal getAllowance() { return allowance; }
    public BigDecimal getNonTaxableAllowance() { return nonTaxableAllowance; }
    public BigDecimal getInsuranceSalary() { return insuranceSalary; }
    public int getDependents() { return dependents; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
}
