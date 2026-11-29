package com.company.erp.modules.leave.domain;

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

/** Leave request state machine: PENDING → APPROVED | REJECTED | CANCELLED; APPROVED → CANCELLED (revoke). */
@Entity
@Table(name = "leave_requests")
public class LeaveRequest extends BaseEntity {

    public enum Status { PENDING, APPROVED, REJECTED, CANCELLED }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "leave_type_id", nullable = false, updatable = false)
    private UUID leaveTypeId;

    @Column(name = "start_date", nullable = false, updatable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false, updatable = false)
    private LocalDate endDate;

    @Column(name = "half_day", nullable = false, updatable = false)
    private boolean halfDay;

    @Column(nullable = false, precision = 5, scale = 1, updatable = false)
    private BigDecimal days;

    @Column(length = 1000, updatable = false)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;

    @Column(name = "requested_by", updatable = false)
    private UUID requestedBy;

    @Column(name = "decided_by")
    private UUID decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decision_note", length = 1000)
    private String decisionNote;

    protected LeaveRequest() {
    }

    public LeaveRequest(UUID companyId, UUID employeeId, UUID leaveTypeId, LocalDate startDate, LocalDate endDate,
            boolean halfDay, BigDecimal days, String reason, UUID requestedBy) {
        this.companyId = companyId;
        this.employeeId = employeeId;
        this.leaveTypeId = leaveTypeId;
        this.startDate = startDate;
        this.endDate = endDate;
        this.halfDay = halfDay;
        this.days = days;
        this.reason = reason == null || reason.isBlank() ? null : reason.trim();
        this.requestedBy = requestedBy;
    }

    public void decide(boolean approve, UUID by, Instant at, String note) {
        if (status != Status.PENDING) {
            throw ErpException.unprocessable("LEAVE_NOT_PENDING", "Only pending requests can be approved or rejected");
        }
        this.status = approve ? Status.APPROVED : Status.REJECTED;
        this.decidedBy = by;
        this.decidedAt = at;
        this.decisionNote = note == null || note.isBlank() ? null : note.trim();
    }

    public void cancel(UUID by, Instant at, String note) {
        if (status != Status.PENDING && status != Status.APPROVED) {
            throw ErpException.unprocessable("LEAVE_NOT_CANCELLABLE", "Only pending or approved requests can be cancelled");
        }
        this.status = Status.CANCELLED;
        this.decidedBy = by;
        this.decidedAt = at;
        if (note != null && !note.isBlank()) this.decisionNote = note.trim();
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getEmployeeId() { return employeeId; }
    public UUID getLeaveTypeId() { return leaveTypeId; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getEndDate() { return endDate; }
    public boolean isHalfDay() { return halfDay; }
    public BigDecimal getDays() { return days; }
    public String getReason() { return reason; }
    public Status getStatus() { return status; }
    public UUID getRequestedBy() { return requestedBy; }
    public UUID getDecidedBy() { return decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public String getDecisionNote() { return decisionNote; }
}
