package com.company.erp.modules.attendance.domain;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "work_schedules")
public class WorkSchedule extends BaseEntity {

    public static final LocalTime DEFAULT_START = LocalTime.of(8, 30);
    public static final LocalTime DEFAULT_END = LocalTime.of(17, 30);
    public static final Set<DayOfWeek> DEFAULT_DAYS = EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY);

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    // wall-clock times: without this they are shifted by the time zone of the server
    @JdbcTypeCode(SqlTypes.LOCAL_TIME)
    @Column(name = "work_start", nullable = false)
    private LocalTime workStart;

    @JdbcTypeCode(SqlTypes.LOCAL_TIME)
    @Column(name = "work_end", nullable = false)
    private LocalTime workEnd;

    @Column(name = "late_grace_minutes", nullable = false)
    private short lateGraceMinutes;

    @Column(name = "work_days", nullable = false, length = 60)
    private String workDays;

    protected WorkSchedule() {
    }

    public WorkSchedule(UUID companyId) {
        this.companyId = companyId;
        update(DEFAULT_START, DEFAULT_END, 10, DEFAULT_DAYS);
    }

    public void update(LocalTime start, LocalTime end, int graceMinutes, Set<DayOfWeek> days) {
        this.workStart = start;
        this.workEnd = end;
        this.lateGraceMinutes = (short) graceMinutes;
        this.workDays = days.stream().sorted().map(DayOfWeek::name).collect(Collectors.joining(","));
    }

    public Set<DayOfWeek> workDaySet() {
        if (workDays == null || workDays.isBlank()) return EnumSet.noneOf(DayOfWeek.class);
        return Arrays.stream(workDays.split(",")).map(String::trim).map(DayOfWeek::valueOf)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(DayOfWeek.class)));
    }

    public UUID getCompanyId() { return companyId; }
    public LocalTime getWorkStart() { return workStart; }
    public LocalTime getWorkEnd() { return workEnd; }
    public int getLateGraceMinutes() { return lateGraceMinutes; }
}
