package com.company.erp.modules.attendance;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Public API: the company's working calendar (work days, hours, public holidays) and attendance facts
 * needed by leave (day counting) and payroll (paid days).
 */
public interface WorkCalendar {

    Schedule schedule(UUID companyId);

    /** Working days in [from, to] (inclusive): configured work weekdays minus company holidays. */
    int workingDays(UUID companyId, LocalDate from, LocalDate to);

    /** Company holidays in [from, to]. */
    Set<LocalDate> holidays(UUID companyId, LocalDate from, LocalDate to);

    /** Days with an attendance record of status PRESENT or LATE in [from, to]. */
    int presentDays(UUID companyId, UUID employeeId, LocalDate from, LocalDate to);

    record Schedule(LocalTime workStart, LocalTime workEnd, int lateGraceMinutes, Set<DayOfWeek> workDays, ZoneId zone) {
    }

    /** Pure working-day count, shared by implementation and tests. */
    static int countWorkingDays(LocalDate from, LocalDate to, Set<DayOfWeek> workDays, Collection<LocalDate> holidays) {
        if (from == null || to == null || to.isBefore(from)) return 0;
        int n = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            if (workDays.contains(d.getDayOfWeek()) && !holidays.contains(d)) n++;
        }
        return n;
    }
}
