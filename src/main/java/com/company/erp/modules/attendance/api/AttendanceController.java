package com.company.erp.modules.attendance.api;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.attendance.application.AttendanceService;
import com.company.erp.modules.attendance.application.AttendanceService.HolidayView;
import com.company.erp.modules.attendance.application.AttendanceService.MyAttendance;
import com.company.erp.modules.attendance.application.AttendanceService.RecordView;
import com.company.erp.modules.attendance.application.AttendanceService.ScheduleView;
import com.company.erp.modules.attendance.application.AttendanceService.SummaryRow;
import com.company.erp.modules.attendance.domain.AttendanceRecord;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Attendance")
class AttendanceController {

    private static final Map<String, String> SORTS = Map.of("workDate", "workDate", "status", "status", "checkInAt", "checkInAt");

    record ManualRequest(UUID employeeId, LocalDate workDate, LocalTime checkIn, LocalTime checkOut,
            AttendanceRecord.Status status, @NotBlank @Size(max = 500) String note, Long version) {
    }

    record ScheduleRequest(@NotNull LocalTime workStart, @NotNull LocalTime workEnd, @NotNull @Min(0) @Max(240) Integer lateGraceMinutes,
            @NotEmpty Set<DayOfWeek> workDays, Long version) {
    }

    record HolidayRequest(@NotNull LocalDate date, @NotBlank @Size(max = 200) String name) {
    }

    private final AttendanceService service;
    private final AccessControl access;

    AttendanceController(AttendanceService service, AccessControl access) {
        this.service = service;
        this.access = access;
    }

    @PostMapping("/me/attendance/check-in")
    RecordView checkIn() {
        return service.checkIn();
    }

    @PostMapping("/me/attendance/check-out")
    RecordView checkOut() {
        return service.checkOut();
    }

    @GetMapping("/me/attendance")
    MyAttendance mine(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.mine(from, to);
    }

    @GetMapping("/attendance")
    PageResponse<RecordView> list(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID employeeId, @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) AttendanceRecord.Status status, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        return service.list(from, to, employeeId, departmentId, status,
                PageQuery.of(page, size, sort, SORTS, Sort.by(Sort.Direction.DESC, "workDate")));
    }

    @GetMapping("/attendance/summary")
    List<SummaryRow> summary(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID departmentId) {
        return service.summary(from, to, departmentId);
    }

    @PostMapping("/attendance")
    @ResponseStatus(HttpStatus.CREATED)
    RecordView create(@Valid @RequestBody ManualRequest r) {
        if (r.employeeId() == null || r.workDate() == null) {
            throw com.company.erp.shared.exceptions.ErpException.badRequest("EMPLOYEE_AND_DATE_REQUIRED",
                    "employeeId and workDate are required");
        }
        return service.saveManual(null, new AttendanceService.ManualCommand(r.employeeId(), r.workDate(), r.checkIn(),
                r.checkOut(), r.status(), r.note(), null));
    }

    @PutMapping("/attendance/{id}")
    RecordView update(@PathVariable UUID id, @Valid @RequestBody ManualRequest r) {
        return service.saveManual(id, new AttendanceService.ManualCommand(null, null, r.checkIn(), r.checkOut(), r.status(),
                r.note(), r.version()));
    }

    @DeleteMapping("/attendance/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    @GetMapping("/attendance/schedule")
    ScheduleView schedule() {
        return service.scheduleView(access.requireCompanyId());
    }

    @PutMapping("/attendance/schedule")
    ScheduleView updateSchedule(@Valid @RequestBody ScheduleRequest r) {
        return service.updateSchedule(r.workStart(), r.workEnd(), r.lateGraceMinutes(), r.workDays(), r.version());
    }

    @GetMapping("/attendance/holidays")
    List<HolidayView> holidays(@RequestParam int year) {
        return service.holidays(year);
    }

    @PostMapping("/attendance/holidays")
    @ResponseStatus(HttpStatus.CREATED)
    HolidayView addHoliday(@Valid @RequestBody HolidayRequest r) {
        return service.addHoliday(r.date(), r.name());
    }

    @DeleteMapping("/attendance/holidays/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteHoliday(@PathVariable UUID id) {
        service.deleteHoliday(id);
    }
}
