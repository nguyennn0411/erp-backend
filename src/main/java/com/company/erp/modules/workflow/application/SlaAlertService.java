package com.company.erp.modules.workflow.application;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.company.erp.modules.attendance.WorkCalendar;
import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.workflow.application.MetricService.Late;

/**
 * Tells, during working hours, who has to act on work that waits longer than its SLA, and the leader KPI-SLA-01 names for it. Each
 * overrun is told once; several found at the same time make one notice per person.
 */
@Service
public class SlaAlertService {

    private static final Logger log = LoggerFactory.getLogger(SlaAlertService.class);

    private final CompanyDirectory companies;
    private final MetricService metrics;
    private final TeamService team;
    private final WorkCalendar calendar;
    private final WorkflowNotifier notify;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final boolean enabled;

    SlaAlertService(CompanyDirectory companies, MetricService metrics, TeamService team, WorkCalendar calendar, WorkflowNotifier notify, JdbcTemplate jdbc,
            TransactionTemplate tx, Clock clock, @Value("${erp.workflow.reminders-enabled:true}") boolean enabled) {
        this.companies = companies;
        this.metrics = metrics;
        this.team = team;
        this.calendar = calendar;
        this.notify = notify;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT2M")
    void scheduled() {
        if (!enabled) return;
        for (CompanyDirectory.CompanySummary c : companies.findAllActive()) {
            try {
                alert(c.id());
            } catch (RuntimeException e) {
                log.warn("SLA alerts of company {} failed: {}", c.id(), e.getClass().getSimpleName());
            }
        }
    }

    public void alert(UUID companyId) {
        tx.executeWithoutResult(s -> {
            if (!team.index(companyId).isEmpty() && working(companyId)) send(companyId);
        });
    }

    private boolean working(UUID companyId) {
        LocalDate today = team.today(companyId);
        return new WorkClock(calendar.schedule(companyId), calendar.holidays(companyId, today, today)).open(clock.instant());
    }

    private void send(UUID companyId) {
        Map<UUID, List<Late>> own = new HashMap<>();
        Map<UUID, List<Late>> led = new HashMap<>();
        for (Late l : metrics.late(companyId)) {
            if (!isNew(companyId, l)) continue;
            UUID person = l.clock().person();
            Set<UUID> act = person != null ? Set.of(person) : notify.approvers(l.clock().task());
            Set<UUID> leaders = new HashSet<>(notify.leaders(companyId, l.clock().metric().escalation()));
            leaders.removeAll(act);
            act.forEach(p -> own.computeIfAbsent(p, x -> new ArrayList<>()).add(l));
            leaders.forEach(p -> led.computeIfAbsent(p, x -> new ArrayList<>()).add(l));
        }
        own.forEach((to, list) -> notify.sla("SLA_LATE", companyId, to, list));
        led.forEach((to, list) -> notify.sla("SLA_LATE_TEAM", companyId, to, list));
    }

    private boolean isNew(UUID companyId, Late l) {
        Instant since = l.clock().since();
        return jdbc.update("INSERT INTO wf_sla_alerts (company_id, task_id, metric, since, alerted_at) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING", companyId,
                l.clock().task().getId(), l.clock().metric().code(), Timestamp.from(since), Timestamp.from(clock.instant())) > 0;
    }
}
