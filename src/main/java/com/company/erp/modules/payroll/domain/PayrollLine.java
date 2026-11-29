package com.company.erp.modules.payroll.domain;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** One employee's payslip in a run; employee code/name are snapshotted for historical accuracy. */
@Entity
@Table(name = "payroll_lines")
public class PayrollLine extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "employee_code", nullable = false, length = 50)
    private String employeeCode;

    @Column(name = "employee_name", nullable = false, length = 200)
    private String employeeName;

    @Column(name = "base_salary", nullable = false, precision = 19, scale = 2)
    private BigDecimal baseSalary;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal allowance;

    @Column(name = "non_taxable_allowance", nullable = false, precision = 19, scale = 2)
    private BigDecimal nonTaxableAllowance;

    @Column(name = "standard_days", nullable = false, precision = 5, scale = 1)
    private BigDecimal standardDays;

    @Column(name = "paid_days", nullable = false, precision = 5, scale = 1)
    private BigDecimal paidDays;

    @Column(name = "earned_base", nullable = false, precision = 19, scale = 2)
    private BigDecimal earnedBase;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal bonus = BigDecimal.ZERO;

    @Column(name = "other_deduction", nullable = false, precision = 19, scale = 2)
    private BigDecimal otherDeduction = BigDecimal.ZERO;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal gross;

    @Column(name = "insurance_base", nullable = false, precision = 19, scale = 2)
    private BigDecimal insuranceBase;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal insurance;

    @Column(nullable = false)
    private short dependents;

    @Column(name = "taxable_income", nullable = false, precision = 19, scale = 2)
    private BigDecimal taxableIncome;

    @Column(name = "income_tax", nullable = false, precision = 19, scale = 2)
    private BigDecimal incomeTax;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal net;

    @Column(length = 500)
    private String note;

    // Insurance salary input is not a column of its own: it is captured in insuranceBase.
    @jakarta.persistence.Transient
    private BigDecimal insuranceSalaryInput;

    protected PayrollLine() {
    }

    public PayrollLine(UUID companyId, UUID runId, UUID employeeId) {
        this.companyId = companyId;
        this.runId = runId;
        this.employeeId = employeeId;
    }

    public void setInputs(String code, String name, BigDecimal baseSalary, BigDecimal allowance, BigDecimal nonTaxableAllowance,
            BigDecimal insuranceSalary, int dependents, BigDecimal standardDays, BigDecimal paidDays) {
        this.employeeCode = code;
        this.employeeName = name;
        this.baseSalary = baseSalary;
        this.allowance = allowance;
        this.nonTaxableAllowance = nonTaxableAllowance;
        this.insuranceSalaryInput = insuranceSalary;
        this.dependents = (short) dependents;
        this.standardDays = standardDays;
        this.paidDays = paidDays;
    }

    public void adjust(BigDecimal paidDays, BigDecimal bonus, BigDecimal otherDeduction, String note) {
        if (paidDays != null) this.paidDays = paidDays;
        if (bonus != null) this.bonus = bonus;
        if (otherDeduction != null) this.otherDeduction = otherDeduction;
        this.note = note == null || note.isBlank() ? null : note.trim();
    }

    public void recalculate(PayrollCalculator.Policy policy, int scale) {
        BigDecimal insuranceSalary = insuranceSalaryInput != null ? insuranceSalaryInput : insuranceBase;
        var r = PayrollCalculator.calculate(new PayrollCalculator.Input(baseSalary, allowance, nonTaxableAllowance,
                insuranceSalary, dependents, standardDays, paidDays, bonus, otherDeduction), policy, scale);
        this.earnedBase = r.earnedBase();
        this.gross = r.gross();
        this.insuranceBase = r.insuranceBase();
        this.insurance = r.insurance();
        this.taxableIncome = r.taxableIncome();
        this.incomeTax = r.incomeTax();
        this.net = r.net();
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getRunId() { return runId; }
    public UUID getEmployeeId() { return employeeId; }
    public String getEmployeeCode() { return employeeCode; }
    public String getEmployeeName() { return employeeName; }
    public BigDecimal getBaseSalary() { return baseSalary; }
    public BigDecimal getAllowance() { return allowance; }
    public BigDecimal getNonTaxableAllowance() { return nonTaxableAllowance; }
    public BigDecimal getStandardDays() { return standardDays; }
    public BigDecimal getPaidDays() { return paidDays; }
    public BigDecimal getEarnedBase() { return earnedBase; }
    public BigDecimal getBonus() { return bonus; }
    public BigDecimal getOtherDeduction() { return otherDeduction; }
    public BigDecimal getGross() { return gross; }
    public BigDecimal getInsuranceBase() { return insuranceBase; }
    public BigDecimal getInsurance() { return insurance; }
    public int getDependents() { return dependents; }
    public BigDecimal getTaxableIncome() { return taxableIncome; }
    public BigDecimal getIncomeTax() { return incomeTax; }
    public BigDecimal getNet() { return net; }
    public String getNote() { return note; }
}
