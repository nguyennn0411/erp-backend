package com.company.erp.modules.payroll.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.persistence.BaseEntity;

/**
 * Payroll run (kỳ lương). State machine: DRAFT → SUBMITTED → APPROVED → PAID, SUBMITTED → DRAFT (rejected).
 * Lines can only change while DRAFT.
 */
@Entity
@Table(name = "payroll_runs")
public class PayrollRun extends BaseEntity {

    public enum Status { DRAFT, SUBMITTED, APPROVED, PAID }

    public enum PaidDaysSource { FULL, ATTENDANCE }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "period_start", nullable = false, updatable = false)
    private LocalDate periodStart;

    @Column(name = "period_end", nullable = false, updatable = false)
    private LocalDate periodEnd;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(name = "paid_days_source", nullable = false, length = 20)
    private PaidDaysSource paidDaysSource;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "standard_days", nullable = false, precision = 5, scale = 1)
    private BigDecimal standardDays;

    @Column(name = "total_gross", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalGross = BigDecimal.ZERO;

    @Column(name = "total_insurance", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalInsurance = BigDecimal.ZERO;

    @Column(name = "total_tax", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalTax = BigDecimal.ZERO;

    @Column(name = "total_net", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalNet = BigDecimal.ZERO;

    @Column(name = "employee_count", nullable = false)
    private int employeeCount;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "submitted_by")
    private UUID submittedBy;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "rejection_note", length = 1000)
    private String rejectionNote;

    protected PayrollRun() {
    }

    public PayrollRun(UUID companyId, String name, LocalDate periodStart, LocalDate periodEnd, PaidDaysSource source,
            String currency, BigDecimal standardDays, UUID createdBy) {
        this.companyId = companyId;
        this.name = name.trim();
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
        this.paidDaysSource = source;
        this.currency = currency;
        this.standardDays = standardDays;
        this.createdBy = createdBy;
    }

    public void requireDraft() {
        if (status != Status.DRAFT) {
            throw ErpException.unprocessable("PAYROLL_NOT_DRAFT", "Only draft payroll runs can be changed");
        }
    }

    public void setTotals(BigDecimal gross, BigDecimal insurance, BigDecimal tax, BigDecimal net, int employees) {
        this.totalGross = gross;
        this.totalInsurance = insurance;
        this.totalTax = tax;
        this.totalNet = net;
        this.employeeCount = employees;
    }

    public void setStandardDays(BigDecimal days) {
        this.standardDays = days;
    }

    public void submit(UUID by, Instant at) {
        requireDraft();
        this.status = Status.SUBMITTED;
        this.submittedBy = by;
        this.submittedAt = at;
        this.rejectionNote = null;
    }

    public void approve(UUID by, Instant at) {
        requireStatus(Status.SUBMITTED);
        this.status = Status.APPROVED;
        this.approvedBy = by;
        this.approvedAt = at;
    }

    public void reject(String note) {
        requireStatus(Status.SUBMITTED);
        this.status = Status.DRAFT;
        this.rejectionNote = note.trim();
        this.submittedBy = null;
        this.submittedAt = null;
    }

    public void markPaid(Instant at) {
        requireStatus(Status.APPROVED);
        this.status = Status.PAID;
        this.paidAt = at;
    }

    private void requireStatus(Status expected) {
        if (status != expected) {
            throw ErpException.unprocessable("INVALID_PAYROLL_TRANSITION",
                    "Payroll run must be " + expected + " for this action (currently " + status + ")");
        }
    }

    public UUID getCompanyId() { return companyId; }
    public String getName() { return name; }
    public LocalDate getPeriodStart() { return periodStart; }
    public LocalDate getPeriodEnd() { return periodEnd; }
    public Status getStatus() { return status; }
    public PaidDaysSource getPaidDaysSource() { return paidDaysSource; }
    public String getCurrency() { return currency; }
    public BigDecimal getStandardDays() { return standardDays; }
    public BigDecimal getTotalGross() { return totalGross; }
    public BigDecimal getTotalInsurance() { return totalInsurance; }
    public BigDecimal getTotalTax() { return totalTax; }
    public BigDecimal getTotalNet() { return totalNet; }
    public int getEmployeeCount() { return employeeCount; }
    public UUID getCreatedBy() { return createdBy; }
    public UUID getSubmittedBy() { return submittedBy; }
    public Instant getSubmittedAt() { return submittedAt; }
    public UUID getApprovedBy() { return approvedBy; }
    public Instant getApprovedAt() { return approvedAt; }
    public Instant getPaidAt() { return paidAt; }
    public String getRejectionNote() { return rejectionNote; }
}
