package com.company.erp.modules.attendance.application;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.attendance.WorkCalendar;
import com.company.erp.modules.attendance.domain.AttendanceRecord;
import com.company.erp.modules.attendance.domain.Holiday;
import com.company.erp.modules.attendance.domain.WorkSchedule;
import com.company.erp.modules.attendance.repository.AttendanceRecordRepository;
import com.company.erp.modules.attendance.repository.HolidayRepository;
import com.company.erp.modules.attendance.repository.WorkScheduleRepository;
import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.employees.EmployeeAccess;
import com.company.erp.modules.employees.EmployeeDirectory;
import com.company.erp.modules.employees.EmployeeDirectory.EmployeeRef;
import com.company.erp.modules.organization.DepartmentAccess.DepartmentFilter;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

/**
 * Daily attendance: self check-in/out (server clock, company time zone, lateness from the work schedule)
 * and manual entries/corrections by HR, which always require a reason.
 */
@Service
public class AttendanceService implements WorkCalendar, com.company.erp.modules.attendance.AttendanceStatistics {

    private static final UUID NONE = new UUID(0, 0);

    public record RecordView(UUID id, UUID employeeId, String employeeCode, String employeeName, LocalDate workDate,
            Instant checkInAt, Instant checkOutAt, String status, String source, Integer workedMinutes, String note,
            long version) {
    }

    public record ManualCommand(UUID employeeId, LocalDate workDate, LocalTime checkIn, LocalTime checkOut,
            AttendanceRecord.Status status, String note, Long version) {
    }

    public record ScheduleView(LocalTime workStart, LocalTime workEnd, int lateGraceMinutes, List<DayOfWeek> workDays,
            String timezone, long version) {
    }

    public record HolidayView(UUID id, LocalDate date, String name) {
    }

    public record SummaryRow(UUID employeeId, String employeeCode, String employeeName, long present, long late, long absent,
            long workedMinutes, int workingDays) {
    }

    public record MyAttendance(RecordView today, LocalDate todayDate, List<RecordView> records, ScheduleView schedule) {
    }

    private final AttendanceRecordRepository records;
    private final WorkScheduleRepository schedules;
    private final HolidayRepository holidays;
    private final EmployeeAccess employeeAccess;
    private final EmployeeDirectory employees;
    private final CompanyDirectory companies;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;

    public AttendanceService(AttendanceRecordRepository records, WorkScheduleRepository schedules, HolidayRepository holidays,
            EmployeeAccess employeeAccess, EmployeeDirectory employees, CompanyDirectory companies, AccessControl access,
            AuditPublisher audit, Clock clock) {
        this.records = records;
        this.schedules = schedules;
        this.holidays = holidays;
        this.employeeAccess = employeeAccess;
        this.employees = employees;
        this.companies = companies;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- self-service

    @Transactional
    public RecordView checkIn() {
        EmployeeRef me = requireWorkingSelf();
        UUID companyId = access.requireCompanyId();
        Schedule s = schedule(companyId);
        ZonedDateTime now = ZonedDateTime.ofInstant(clock.instant(), s.zone());
        LocalDate today = now.toLocalDate();
        AttendanceRecord r = records.findByCompanyIdAndEmployeeIdAndWorkDate(companyId, me.id(), today)
                .orElseGet(() -> new AttendanceRecord(companyId, me.id(), today));
        if (r.getCheckInAt() != null) {
            throw ErpException.conflict("ALREADY_CHECKED_IN", "You have already checked in today");
        }
        boolean late = now.toLocalTime().isAfter(s.workStart().plusMinutes(s.lateGraceMinutes()));
        r.checkIn(now.toInstant(), late ? AttendanceRecord.Status.LATE : AttendanceRecord.Status.PRESENT, CurrentUser.id());
        records.saveAndFlush(r);
        return view(r, Map.of(me.id(), me));
    }

    @Transactional
    public RecordView checkOut() {
        EmployeeRef me = requireWorkingSelf();
        UUID companyId = access.requireCompanyId();
        Schedule s = schedule(companyId);
        ZonedDateTime now = ZonedDateTime.ofInstant(clock.instant(), s.zone());
        AttendanceRecord r = records.findByCompanyIdAndEmployeeIdAndWorkDate(companyId, me.id(), now.toLocalDate())
                .filter(x -> x.getCheckInAt() != null)
                .orElseThrow(() -> ErpException.conflict("NOT_CHECKED_IN", "Check in before checking out"));
        if (r.getCheckOutAt() != null) {
            throw ErpException.conflict("ALREADY_CHECKED_OUT", "You have already checked out today");
        }
        r.checkOut(now.toInstant(), CurrentUser.id());
        records.saveAndFlush(r);
        return view(r, Map.of(me.id(), me));
    }

    @Transactional(readOnly = true)
    public MyAttendance mine(LocalDate from, LocalDate to) {
        EmployeeRef me = employeeAccess.requireCurrentEmployee();
        UUID companyId = access.requireCompanyId();
        Schedule s = schedule(companyId);
        LocalDate today = LocalDate.ofInstant(clock.instant(), s.zone());
        LocalDate f = from == null ? today.withDayOfMonth(1) : from;
        LocalDate t = to == null ? today : to;
        requireRange(f, t);
        var list = records.findByCompanyIdAndEmployeeIdAndWorkDateBetweenOrderByWorkDateDesc(companyId, me.id(), f, t);
        Map<UUID, EmployeeRef> idx = Map.of(me.id(), me);
        RecordView todayView = records.findByCompanyIdAndEmployeeIdAndWorkDate(companyId, me.id(), today)
                .map(r -> view(r, idx)).orElse(null);
        return new MyAttendance(todayView, today, list.stream().map(r -> view(r, idx)).toList(), scheduleView(companyId));
    }

    // ---------------------------------------------------------------- management

    @Transactional(readOnly = true)
    public PageResponse<RecordView> list(LocalDate from, LocalDate to, UUID employeeId, UUID departmentId,
            AttendanceRecord.Status status, Pageable pageable) {
        DepartmentFilter filter = employeeAccess.requireAny("attendance:read");
        UUID companyId = access.requireCompanyId();
        requireRange(from, to);
        Map<UUID, EmployeeRef> visible = visibleEmployees(companyId, filter, departmentId);
        boolean restrict = !filter.all() || departmentId != null;
        var page = records.search(companyId, from, to, employeeId, status, restrict,
                visible.isEmpty() ? Set.of(NONE) : visible.keySet(), pageable);
        Map<UUID, EmployeeRef> idx = restrict ? visible
                : employees.findAll(companyId, page.getContent().stream().map(AttendanceRecord::getEmployeeId).collect(Collectors.toSet()));
        return PageResponse.of(page, r -> view(r, idx));
    }

    @Transactional(readOnly = true)
    public List<SummaryRow> summary(LocalDate from, LocalDate to, UUID departmentId) {
        DepartmentFilter filter = employeeAccess.requireAny("attendance:read");
        UUID companyId = access.requireCompanyId();
        requireRange(from, to);
        Map<UUID, EmployeeRef> visible = visibleEmployees(companyId, filter, departmentId);
        Map<UUID, AttendanceRecordRepository.SummaryRow> byEmployee = new HashMap<>();
        records.summary(companyId, from, to).forEach(r -> byEmployee.put(r.getEmployeeId(), r));
        int workingDays = workingDays(companyId, from, to);
        return visible.values().stream().filter(e -> !e.terminated() || byEmployee.containsKey(e.id()))
                .sorted(java.util.Comparator.comparing(EmployeeRef::code))
                .map(e -> {
                    var r = byEmployee.get(e.id());
                    return new SummaryRow(e.id(), e.code(), e.fullName(), r == null ? 0 : r.getPresent(), r == null ? 0 : r.getLate(),
                            r == null ? 0 : r.getAbsent(), r == null ? 0 : r.getWorkedMinutes(), workingDays);
                }).toList();
    }

    @Transactional
    public RecordView saveManual(UUID recordId, ManualCommand cmd) {
        UUID companyId = access.requireCompanyId();
        AttendanceRecord r;
        EmployeeRef employee;
        if (recordId == null) {
            employee = employeeAccess.load(cmd.employeeId());
            employeeAccess.require("attendance:create", employee);
            r = records.findByCompanyIdAndEmployeeIdAndWorkDate(companyId, employee.id(), cmd.workDate()).orElse(null);
            if (r != null) {
                throw ErpException.conflict("ATTENDANCE_EXISTS", "An attendance record already exists for this day; edit it instead");
            }
            r = new AttendanceRecord(companyId, employee.id(), cmd.workDate());
        } else {
            r = records.findByIdAndCompanyId(recordId, companyId).orElseThrow(() -> ErpException.notFound("attendance"));
            employee = employeeAccess.load(r.getEmployeeId());
            employeeAccess.require("attendance:update", employee);
            if (cmd.version() == null || cmd.version().longValue() != r.getVersion()) {
                throw ErpException.conflict("CONCURRENT_MODIFICATION", "The record was modified by someone else. Reload and try again.");
            }
        }
        if (cmd.note() == null || cmd.note().isBlank()) {
            throw ErpException.badRequest("REASON_REQUIRED", "A reason is required for manual attendance entries");
        }
        Schedule s = schedule(companyId);
        LocalDate date = r.getWorkDate();
        if (date.isAfter(LocalDate.ofInstant(clock.instant(), s.zone()))) {
            throw ErpException.unprocessable("FUTURE_DATE", "Attendance cannot be recorded for a future date");
        }
        Instant in = cmd.checkIn() == null ? null : date.atTime(cmd.checkIn()).atZone(s.zone()).toInstant();
        Instant out = cmd.checkOut() == null ? null : date.atTime(cmd.checkOut()).atZone(s.zone()).toInstant();
        if (out != null && (in == null || out.isBefore(in))) {
            throw ErpException.badRequest("INVALID_TIMES", "Check-out must be after check-in");
        }
        AttendanceRecord.Status status = cmd.status();
        if (status == null) {
            status = in == null ? AttendanceRecord.Status.ABSENT
                    : cmd.checkIn().isAfter(s.workStart().plusMinutes(s.lateGraceMinutes())) ? AttendanceRecord.Status.LATE
                    : AttendanceRecord.Status.PRESENT;
        }
        if (status != AttendanceRecord.Status.ABSENT && in == null) {
            throw ErpException.badRequest("CHECK_IN_REQUIRED", "Present/late records need a check-in time");
        }
        r.setManual(in, out, status, cmd.note(), CurrentUser.id());
        records.saveAndFlush(r);
        audit.record(recordId == null ? "attendance.created" : "attendance.updated", "attendance", r.getId(),
                "Manual attendance for " + employee.fullName() + " on " + date,
                Map.of("employeeId", employee.id().toString(), "date", date.toString(), "status", status.name()));
        return view(r, Map.of(employee.id(), employee));
    }

    @Transactional
    public void delete(UUID id) {
        AttendanceRecord r = records.findByIdAndCompanyId(id, access.requireCompanyId())
                .orElseThrow(() -> ErpException.notFound("attendance"));
        EmployeeRef employee = employeeAccess.load(r.getEmployeeId());
        employeeAccess.require("attendance:delete", employee);
        records.delete(r);
        audit.record("attendance.deleted", "attendance", r.getId(), "Deleted attendance of " + employee.fullName(),
                Map.of("employeeId", employee.id().toString(), "date", r.getWorkDate().toString()));
    }

    // ---------------------------------------------------------------- schedule & holidays

    @Transactional(readOnly = true)
    public ScheduleView scheduleView(UUID companyId) {
        WorkSchedule ws = schedules.findByCompanyId(companyId).orElseGet(() -> new WorkSchedule(companyId));
        return new ScheduleView(ws.getWorkStart(), ws.getWorkEnd(), ws.getLateGraceMinutes(),
                ws.workDaySet().stream().sorted().toList(), zone(companyId).getId(), ws.getVersion() == null ? 0 : ws.getVersion());
    }

    @Transactional
    public ScheduleView updateSchedule(LocalTime start, LocalTime end, int grace, Set<DayOfWeek> days, Long version) {
        access.require("attendance:manage");
        UUID companyId = access.requireCompanyId();
        if (!end.isAfter(start)) throw ErpException.badRequest("INVALID_TIMES", "Work end must be after work start");
        if (days == null || days.isEmpty()) throw ErpException.badRequest("WORK_DAYS_REQUIRED", "Select at least one work day");
        WorkSchedule ws = schedules.findByCompanyId(companyId).orElse(null);
        if (ws == null) {
            ws = new WorkSchedule(companyId);
        } else if (version == null || version.longValue() != ws.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The schedule was modified by someone else. Reload and try again.");
        }
        ws.update(start, end, grace, days);
        schedules.saveAndFlush(ws);
        audit.record("attendance.schedule_updated", "work_schedule", ws.getId(), "Updated work schedule",
                Map.of("start", start.toString(), "end", end.toString(), "days", days.toString()));
        return scheduleView(companyId);
    }

    @Transactional(readOnly = true)
    public List<HolidayView> holidays(int year) {
        UUID companyId = access.requireCompanyId();
        return holidays.findByCompanyIdAndDateBetweenOrderByDateAsc(companyId, LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31))
                .stream().map(h -> new HolidayView(h.getId(), h.getDate(), h.getName())).toList();
    }

    @Transactional
    public HolidayView addHoliday(LocalDate date, String name) {
        access.require("attendance:manage");
        UUID companyId = access.requireCompanyId();
        if (holidays.existsByCompanyIdAndDate(companyId, date)) {
            throw ErpException.conflict("HOLIDAY_EXISTS", "A holiday already exists on this date");
        }
        Holiday h = holidays.save(new Holiday(companyId, date, name));
        audit.record("attendance.holiday_added", "holiday", h.getId(), "Added holiday " + name, Map.of("date", date.toString()));
        return new HolidayView(h.getId(), h.getDate(), h.getName());
    }

    @Transactional
    public void deleteHoliday(UUID id) {
        access.require("attendance:manage");
        Holiday h = holidays.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("holiday"));
        holidays.delete(h);
        audit.record("attendance.holiday_deleted", "holiday", h.getId(), "Deleted holiday " + h.getName(),
                Map.of("date", h.getDate().toString()));
    }

    // ---------------------------------------------------------------- WorkCalendar (public API)

    @Override
    @Transactional(readOnly = true)
    public Schedule schedule(UUID companyId) {
        WorkSchedule ws = schedules.findByCompanyId(companyId).orElseGet(() -> new WorkSchedule(companyId));
        return new Schedule(ws.getWorkStart(), ws.getWorkEnd(), ws.getLateGraceMinutes(), ws.workDaySet(), zone(companyId));
    }

    @Override
    @Transactional(readOnly = true)
    public int workingDays(UUID companyId, LocalDate from, LocalDate to) {
        if (to.isBefore(from)) return 0;
        return WorkCalendar.countWorkingDays(from, to, schedule(companyId).workDays(), holidays(companyId, from, to));
    }

    @Override
    @Transactional(readOnly = true)
    public Set<LocalDate> holidays(UUID companyId, LocalDate from, LocalDate to) {
        return holidays.findByCompanyIdAndDateBetweenOrderByDateAsc(companyId, from, to).stream().map(Holiday::getDate).collect(Collectors.toSet());
    }

    @Override
    @Transactional(readOnly = true)
    public int presentDays(UUID companyId, UUID employeeId, LocalDate from, LocalDate to) {
        return (int) records.countPresent(companyId, employeeId, from, to);
    }

    @Override
    @Transactional(readOnly = true)
    public long checkedInToday(UUID companyId) {
        return records.countByCompanyIdAndWorkDateAndCheckInAtIsNotNull(companyId, LocalDate.ofInstant(clock.instant(), zone(companyId)));
    }

    // ----------------------------------------------------------------

    private EmployeeRef requireWorkingSelf() {
        EmployeeRef me = employeeAccess.requireCurrentEmployee();
        if (me.terminated()) {
            throw ErpException.unprocessable("EMPLOYEE_TERMINATED", "Terminated employees cannot record attendance");
        }
        return me;
    }

    private Map<UUID, EmployeeRef> visibleEmployees(UUID companyId, DepartmentFilter filter, UUID departmentId) {
        java.util.Collection<UUID> departments = filter.all() ? null : filter.ids();
        if (departmentId != null) {
            if (!filter.allows(departmentId)) return Map.of();
            departments = Set.of(departmentId);
        }
        return employees.list(companyId, departments).stream().collect(Collectors.toMap(EmployeeRef::id, e -> e));
    }

    private static void requireRange(LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from)) {
            throw ErpException.badRequest("INVALID_RANGE", "A valid date range (from <= to) is required");
        }
        if (from.plusDays(366).isBefore(to)) {
            throw ErpException.badRequest("RANGE_TOO_LARGE", "The date range must not exceed one year");
        }
    }

    private ZoneId zone(UUID companyId) {
        return companies.findById(companyId).map(c -> ZoneId.of(c.timezone())).orElse(ZoneId.of("Asia/Ho_Chi_Minh"));
    }

    private static RecordView view(AttendanceRecord r, Map<UUID, EmployeeRef> idx) {
        EmployeeRef e = idx.get(r.getEmployeeId());
        return new RecordView(r.getId(), r.getEmployeeId(), e == null ? null : e.code(), e == null ? null : e.fullName(),
                r.getWorkDate(), r.getCheckInAt(), r.getCheckOutAt(), r.getStatus().name(), r.getSource().name(),
                r.getWorkedMinutes(), r.getNote(), r.getVersion() == null ? 0 : r.getVersion());
    }
}
