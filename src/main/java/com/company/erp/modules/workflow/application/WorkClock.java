package com.company.erp.modules.workflow.application;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;

import com.company.erp.modules.attendance.WorkCalendar;
import com.company.erp.modules.attendance.WorkCalendar.Schedule;

/** Working time between two moments: the company's hours on its work days, without holidays. */
record WorkClock(Schedule schedule, Set<LocalDate> holidays) {

    double minutes(Instant from, Instant to) {
        if (!to.isAfter(from)) return 0;
        long seconds = 0;
        for (LocalDate d = day(from); !d.isAfter(day(to)); d = d.plusDays(1)) {
            if (days(d, d) == 0) continue;
            Instant start = opening(d);
            Instant end = d.atTime(schedule.workEnd()).atZone(schedule.zone()).toInstant();
            Instant a = start.isAfter(from) ? start : from;
            Instant b = end.isBefore(to) ? end : to;
            if (b.isAfter(a)) seconds += Duration.between(a, b).toSeconds();
        }
        return seconds / 60.0;
    }

    /** Whether people are at work at this moment. */
    boolean open(Instant at) {
        LocalDate d = day(at);
        return days(d, d) > 0 && !at.isBefore(opening(d)) && at.isBefore(d.atTime(schedule.workEnd()).atZone(schedule.zone()).toInstant());
    }

    double minutesPerDay() {
        return Duration.between(schedule.workStart(), schedule.workEnd()).toSeconds() / 60.0;
    }

    int days(LocalDate from, LocalDate to) {
        return WorkCalendar.countWorkingDays(from, to, schedule.workDays(), holidays);
    }

    Instant opening(LocalDate d) {
        return d.atTime(schedule.workStart()).atZone(schedule.zone()).toInstant();
    }

    LocalDate day(Instant at) {
        return LocalDate.ofInstant(at, schedule.zone());
    }
}
