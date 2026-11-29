package com.company.erp.modules.payroll.domain;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import org.hibernate.annotations.ColumnTransformer;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "payroll_policies")
public class PayrollPolicy extends BaseEntity {

    /**
     * Defaults for Vietnam (monthly, VND): employee social/health/unemployment insurance 8% + 1.5% + 1%, family
     * deductions 15.5M / 6.2M VND (the 2026 levels as understood when this was written) and the 7-bracket progressive
     * schedule. These are starting values only and are NOT legal advice: the company's accountant must confirm them
     * against current law (they are editable via the policy API).
     */
    public static final BigDecimal DEFAULT_INSURANCE_RATE = new BigDecimal("0.1050");
    public static final BigDecimal DEFAULT_PERSONAL_DEDUCTION = new BigDecimal("15500000");
    public static final BigDecimal DEFAULT_DEPENDENT_DEDUCTION = new BigDecimal("6200000");
    public static final String DEFAULT_BRACKETS = "[{\"upTo\":5000000,\"rate\":0.05},{\"upTo\":10000000,\"rate\":0.10},"
            + "{\"upTo\":18000000,\"rate\":0.15},{\"upTo\":32000000,\"rate\":0.20},{\"upTo\":52000000,\"rate\":0.25},"
            + "{\"upTo\":80000000,\"rate\":0.30},{\"upTo\":null,\"rate\":0.35}]";

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "employee_insurance_rate", nullable = false, precision = 6, scale = 4)
    private BigDecimal employeeInsuranceRate;

    @Column(name = "insurance_salary_cap", precision = 19, scale = 2)
    private BigDecimal insuranceSalaryCap;

    @Column(name = "personal_deduction", nullable = false, precision = 19, scale = 2)
    private BigDecimal personalDeduction;

    @Column(name = "dependent_deduction", nullable = false, precision = 19, scale = 2)
    private BigDecimal dependentDeduction;

    @Column(name = "tax_brackets", nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String taxBrackets;

    protected PayrollPolicy() {
    }

    public PayrollPolicy(UUID companyId) {
        this.companyId = companyId;
        update(DEFAULT_INSURANCE_RATE, null, DEFAULT_PERSONAL_DEDUCTION, DEFAULT_DEPENDENT_DEDUCTION, DEFAULT_BRACKETS);
    }

    public void update(BigDecimal insuranceRate, BigDecimal insuranceCap, BigDecimal personalDeduction,
            BigDecimal dependentDeduction, String taxBracketsJson) {
        this.employeeInsuranceRate = insuranceRate;
        this.insuranceSalaryCap = insuranceCap;
        this.personalDeduction = personalDeduction;
        this.dependentDeduction = dependentDeduction;
        this.taxBrackets = taxBracketsJson;
    }

    public UUID getCompanyId() { return companyId; }
    public BigDecimal getEmployeeInsuranceRate() { return employeeInsuranceRate; }
    public BigDecimal getInsuranceSalaryCap() { return insuranceSalaryCap; }
    public BigDecimal getPersonalDeduction() { return personalDeduction; }
    public BigDecimal getDependentDeduction() { return dependentDeduction; }
    public String getTaxBrackets() { return taxBrackets; }
}
