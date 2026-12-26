package com.company.erp.modules.workflow.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.workflow.domain.Handoff;
import com.company.erp.modules.workflow.domain.HandoffStatus;
import com.company.erp.modules.workflow.domain.Issue;
import com.company.erp.modules.workflow.domain.IssueStatus;
import com.company.erp.modules.workflow.domain.RoleCode;
import com.company.erp.modules.workflow.domain.TaskStatus;
import com.company.erp.modules.workflow.domain.TeamMember;
import com.company.erp.modules.workflow.domain.WorkflowTask;
import com.company.erp.modules.workflow.repository.HandoffRepository;
import com.company.erp.modules.workflow.repository.IssueRepository;
import com.company.erp.modules.workflow.repository.WorkflowTaskRepository;

/**
 * One digest per person and day, from 8:00 in the company's time zone: what is late or due by tomorrow. Operations managers get a
 * second one about the whole team. Nobody gets an empty one. If the server was off at 8:00 it is sent as soon as it runs again.
 */
@Service
public class ReminderService {

    private static final Logger log = LoggerFactory.getLogger(ReminderService.class);
    private static final int FROM_HOUR = 8;
    private static final Set<TaskStatus> WITH_ASSIGNEE = EnumSet.of(TaskStatus.TODO, TaskStatus.IN_PROGRESS, TaskStatus.REVISION, TaskStatus.BLOCKED);

    private final CompanyDirectory companies;
    private final TeamService team;
    private final WorkflowTaskRepository tasks;
    private final HandoffRepository handoffs;
    private final IssueRepository issues;
    private final WorkflowNotifier notify;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final boolean enabled;

    ReminderService(CompanyDirectory companies, TeamService team, WorkflowTaskRepository tasks, HandoffRepository handoffs, IssueRepository issues,
            WorkflowNotifier notify, TransactionTemplate tx, Clock clock, @Value("${erp.workflow.reminders-enabled:true}") boolean enabled) {
        this.companies = companies;
        this.team = team;
        this.tasks = tasks;
        this.handoffs = handoffs;
        this.issues = issues;
        this.notify = notify;
        this.tx = tx;
        this.clock = clock;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT1M")
    void scheduled() {
        if (!enabled) return;
        for (CompanyDirectory.CompanySummary c : companies.findAllActive()) {
            try {
                remind(c.id(), ZoneId.of(c.timezone()));
            } catch (RuntimeException e) {
                log.warn("Reminders of company {} failed: {}", c.id(), e.getClass().getSimpleName());
            }
        }
    }

    public void remind(UUID companyId, ZoneId zone) {
        ZonedDateTime now = clock.instant().atZone(zone);
        if (now.getHour() >= FROM_HOUR) tx.executeWithoutResult(s -> send(companyId, now.toLocalDate()));
    }

    private void send(UUID companyId, LocalDate today) {
        List<TeamMember> people = team.index(companyId).values().stream().filter(TeamMember::isActive).toList();
        if (people.isEmpty()) return;
        List<WorkflowTask> open = tasks.findByCompanyIdAndStatusIn(companyId,
                EnumSet.complementOf(EnumSet.of(TaskStatus.DONE, TaskStatus.CANCELLED, TaskStatus.APPROVED)));
        List<Handoff> sent = handoffs.findByCompanyIdAndStatus(companyId, HandoffStatus.SENT);
        List<Issue> trouble = issues.search(companyId, IssueService.OPEN, null, null, PageRequest.of(0, 1000));
        Predicate<WorkflowTask> late = t -> t.getDeadline().isBefore(today);
        for (TeamMember m : people) {
            UUID id = m.getUserId();
            List<WorkflowTask> mine = open.stream().filter(t -> t.getAssigneeId().equals(id) && WITH_ASSIGNEE.contains(t.getStatus())).toList();
            digest("DAILY_REMINDER", companyId, id, "daily:" + today, Map.of(
                    "overdue", mine.stream().filter(late).count(),
                    "soon", mine.stream().filter(t -> !late.test(t) && !t.getDeadline().isAfter(today.plusDays(1))).count(),
                    "check", open.stream().filter(t -> waitsForCheck(t, id) && !t.getDeadline().isAfter(today.plusDays(1))).count(),
                    "receive", sent.stream().filter(h -> h.getReceiverId().equals(id) && !h.getDueDate().isAfter(today)).count(),
                    "issues", trouble.stream().filter(i -> i.getOwnerId().equals(id) && i.getStatus() != IssueStatus.READY_FOR_RECHECK
                            && !i.getDueDate().isAfter(today)).count()));
            if (m.getRoleCode() == RoleCode.QL) {
                digest("TEAM_REMINDER", companyId, id, "team:" + today, Map.of(
                        "overdue", open.stream().filter(late).count(),
                        "receive", sent.stream().filter(h -> h.getDueDate().isBefore(today)).count(),
                        "issues", trouble.stream().filter(i -> i.getDueDate().isBefore(today)).count()));
            }
        }
    }

    private void digest(String kind, UUID companyId, UUID to, String key, Map<String, Long> counts) {
        Map<String, String> params = new TreeMap<>();
        counts.forEach((k, n) -> {
            if (n > 0) params.put(k, n.toString());
        });
        if (!params.isEmpty()) notify.reminder(kind, companyId, to, params, key);
    }

    private static boolean waitsForCheck(WorkflowTask t, UUID person) {
        return t.getStatus() == TaskStatus.QC_PENDING && person.equals("PASS".equals(t.getQcResult()) ? t.getApproverId() : t.getReviewerId());
    }
}
