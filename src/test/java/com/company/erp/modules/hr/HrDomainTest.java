package com.company.erp.modules.hr;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.company.erp.modules.attendance.WorkCalendar;
import com.company.erp.modules.kpi.domain.KpiGoal;
import com.company.erp.modules.tasks.domain.Task;

/** Pure domain rules of attendance calendar, KPI scoring and task transitions. */
class HrDomainTest {

    @Test
    void workingDaysExcludeWeekendsAndHolidays() {
        Set<DayOfWeek> monFri = EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
        // February 2027: 20 weekdays
        assertThat(WorkCalendar.countWorkingDays(LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 28), monFri, Set.of())).isEqualTo(20);
        assertThat(WorkCalendar.countWorkingDays(LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 28), monFri,
                Set.of(LocalDate.of(2027, 2, 8), LocalDate.of(2027, 2, 13)))).isEqualTo(19); // 13th is a Saturday
        Set<DayOfWeek> monSat = EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.SATURDAY);
        assertThat(WorkCalendar.countWorkingDays(LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 7), monSat, Set.of())).isEqualTo(6);
        assertThat(WorkCalendar.countWorkingDays(LocalDate.of(2027, 2, 7), LocalDate.of(2027, 2, 1), monFri, Set.of())).isZero();
    }

    private static KpiGoal goal(String target, String actual, String weight, KpiGoal.Direction dir, KpiGoal.Status status) {
        KpiGoal g = new KpiGoal(UUID.randomUUID(), UUID.randomUUID(), null);
        g.update("2027-Q1", "g", null, null, new BigDecimal(target), new BigDecimal(weight), dir, status);
        g.recordActual(new BigDecimal(actual));
        return g;
    }

    @Test
    void kpiScoreIsWeightedCappedAndIgnoresCancelledGoals() {
        KpiGoal over = goal("100", "300", "50", KpiGoal.Direction.HIGHER_IS_BETTER, KpiGoal.Status.ACTIVE);
        assertThat(over.achievement()).isEqualByComparingTo("1.5");
        KpiGoal lower = goal("2", "0", "50", KpiGoal.Direction.LOWER_IS_BETTER, KpiGoal.Status.ACTIVE);
        assertThat(lower.achievement()).isEqualByComparingTo("1.5");
        KpiGoal half = goal("10", "5", "50", KpiGoal.Direction.HIGHER_IS_BETTER, KpiGoal.Status.COMPLETED);
        KpiGoal cancelled = goal("10", "0", "100", KpiGoal.Direction.HIGHER_IS_BETTER, KpiGoal.Status.CANCELLED);
        assertThat(KpiGoal.score(List.of(over, half, cancelled))).isEqualByComparingTo("100.0");
        assertThat(KpiGoal.score(List.of(cancelled))).isNull();
    }

    @Test
    void taskTransitionsDistinguishWorkAndControl() {
        assertThat(Task.allowed(Task.Status.TODO, Task.Status.IN_PROGRESS, false)).isTrue();
        assertThat(Task.allowed(Task.Status.IN_REVIEW, Task.Status.DONE, false)).isFalse();
        assertThat(Task.allowed(Task.Status.IN_REVIEW, Task.Status.DONE, true)).isTrue();
        assertThat(Task.allowed(Task.Status.TODO, Task.Status.CANCELLED, false)).isFalse();
        assertThat(Task.allowed(Task.Status.DONE, Task.Status.IN_PROGRESS, true)).isTrue();
        assertThat(Task.allowed(Task.Status.CANCELLED, Task.Status.DONE, true)).isFalse();
    }
}
