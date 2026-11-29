package com.company.erp.modules.attendance.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "attendance_records")
public class AttendanceRecord extends BaseEntity {

    public enum Status { PRESENT, LATE, ABSENT }

    public enum Source { SELF, MANUAL }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "work_date", nullable = false, updatable = false)
    private LocalDate workDate;

    @Column(name = "check_in_at")
    private Instant checkInAt;

    @Column(name = "check_out_at")
    private Instant checkOutAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Source source;

    @Column(name = "worked_minutes")
    private Integer workedMinutes;

    @Column(length = 500)
    private String note;

    @Column(name = "updated_by")
    private UUID updatedBy;

    protected AttendanceRecord() {
    }

    public AttendanceRecord(UUID companyId, UUID employeeId, LocalDate workDate) {
        this.companyId = companyId;
        this.employeeId = employeeId;
        this.workDate = workDate;
    }

    public void checkIn(Instant at, Status status, UUID by) {
        this.checkInAt = at;
        this.status = status;
        this.source = Source.SELF;
        this.updatedBy = by;
    }

    public void checkOut(Instant at, UUID by) {
        this.checkOutAt = at;
        this.workedMinutes = (int) Duration.between(checkInAt, at).toMinutes();
        this.updatedBy = by;
    }

    public void setManual(Instant in, Instant out, Status status, String note, UUID by) {
        this.checkInAt = in;
        this.checkOutAt = out;
        this.status = status;
        this.source = Source.MANUAL;
        this.workedMinutes = in != null && out != null ? (int) Duration.between(in, out).toMinutes() : null;
        this.note = note == null || note.isBlank() ? null : note.trim();
        this.updatedBy = by;
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getEmployeeId() { return employeeId; }
    public LocalDate getWorkDate() { return workDate; }
    public Instant getCheckInAt() { return checkInAt; }
    public Instant getCheckOutAt() { return checkOutAt; }
    public Status getStatus() { return status; }
    public Source getSource() { return source; }
    public Integer getWorkedMinutes() { return workedMinutes; }
    public String getNote() { return note; }
}
