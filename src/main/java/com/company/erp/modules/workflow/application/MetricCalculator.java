package com.company.erp.modules.workflow.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.company.erp.modules.workflow.domain.BlockedKind;
import com.company.erp.modules.workflow.domain.Decision;
import com.company.erp.modules.workflow.domain.Issue;
import com.company.erp.modules.workflow.domain.IssueStatus;
import com.company.erp.modules.workflow.domain.Metric;
import com.company.erp.modules.workflow.domain.QcLevel;
import com.company.erp.modules.workflow.domain.QcLog;
import com.company.erp.modules.workflow.domain.QcResult;
import com.company.erp.modules.workflow.domain.RoleCode;
import com.company.erp.modules.workflow.domain.TaskEvent;
import com.company.erp.modules.workflow.domain.TaskStatus;
import com.company.erp.modules.workflow.domain.WorkflowTask;

/**
 * Turns the history of tasks, checks and issues into single observations of the automatic metrics. A person never answers for time in
 * which the work was blocked, waited for another task or for the product's C2, or was not due to begin yet.
 */
final class MetricCalculator {

    /** {@code person}: null for the whole team. {@code excluded}: not counted because others held the work up. */
    record Observation(Metric metric, UUID person, LocalDate day, double value, boolean excluded) {
    }

    /** A clock that is running now; {@code person} may be unknown (any approver), {@code since} tells its rounds apart. */
    record Running(Metric metric, WorkflowTask task, UUID person, Instant since, double value) {
    }

    /** Status of a task from {@code from} until {@code to} (null: still). */
    private record Span(TaskStatus status, BlockedKind kind, UUID assignee, Instant from, Instant to) {
    }

    private static final Map<String, Metric> PRODUCTION = Map.of("CREATIVE_BRIEF", Metric.S02_02, "IMAGE", Metric.S03_01, "VIDEO", Metric.S04_01,
            "PRODUCT_LISTING", Metric.S05_01, "ADS_SETUP", Metric.S06_01);

    private final WorkClock clock;
    private final Instant now;
    private final Map<UUID, RoleCode> roles;
    private final Map<UUID, WorkflowTask> tasks;
    private final Map<UUID, List<TaskEvent>> events;
    final List<Observation> observations = new ArrayList<>();
    final List<Running> running = new ArrayList<>();
    private final Set<UUID> listed = new HashSet<>();

    MetricCalculator(WorkClock clock, Instant now, Map<UUID, RoleCode> roles, Map<UUID, WorkflowTask> tasks, Map<UUID, List<TaskEvent>> events) {
        this.clock = clock;
        this.now = now;
        this.roles = roles;
        this.tasks = tasks;
        this.events = events;
    }

    void task(WorkflowTask t, List<QcLog> logs) {
        List<Span> spans = spans(t);
        if (t.getStatus() == TaskStatus.DONE) onTime(t, spans);
        checks(t, logs);
        if (t.getStatus() == TaskStatus.CANCELLED || t.getExternalRef() != null || !complete(t, spans)) return; // imported work began before the ERP knew it
        Instant due = due(t);
        if (due == null) return;
        acceptance(t, spans, due);
        Metric production = PRODUCTION.get(t.getTaskType());
        if (production != null) production(production, t, spans, due);
    }

    /** Critical issues: closed by the due date, or late from the day after it. */
    void critical(Issue i, LocalDate today) {
        boolean closed = i.getStatus() == IssueStatus.CLOSED;
        if (closed && !i.getClosedOn().isAfter(i.getDueDate())) add(Metric.K01_03, null, i.getClosedOn(), 1, false);
        else if (i.getDueDate().isBefore(today)) add(Metric.K01_03, null, i.getDueDate().plusDays(1), 0, false);
    }

    private void onTime(WorkflowTask t, List<Span> spans) {
        double value = t.getCompletedOn().isAfter(t.getDeadline()) ? 0 : 1;
        add(Metric.K01_01, null, t.getCompletedOn(), value, held(t, spans, EnumSet.of(BlockedKind.EXTERNAL)));
        RoleCode role = roles.get(t.getAssigneeId());
        Metric m = role == RoleCode.CT ? Metric.K02_01 : role == RoleCode.VE ? Metric.K04_02 : null;
        if (m != null) add(m, t.getAssigneeId(), t.getCompletedOn(), value, held(t, spans, EnumSet.allOf(BlockedKind.class)));
    }

    /** Blocked at a time when the work should already have been running. */
    private boolean held(WorkflowTask t, List<Span> spans, Set<BlockedKind> kinds) {
        Instant start = clock.opening(t.getStartDate());
        return spans.stream().anyMatch(s -> s.status() == TaskStatus.BLOCKED && kinds.contains(s.kind()) && (s.to() == null || s.to().isAfter(start)));
    }

    private void checks(WorkflowTask t, List<QcLog> logs) {
        Instant submitted = null;
        Instant passed = null;
        boolean first = true;
        for (QcLog l : logs) {
            Instant at = l.getCreatedAt();
            LocalDate day = clock.day(at);
            if (l.getLevel() != QcLevel.SELF_QC) add(Metric.K01_02, null, day, l.getEvidence() == null ? 0 : 1, false);
            switch (l.getLevel()) {
                case SELF_QC -> {
                    submitted = at;
                    passed = null;
                }
                case LEADER_QC -> {
                    boolean ok = l.getResult() != QcResult.FAIL;
                    if (submitted != null && roles.get(l.getReviewerId()) == RoleCode.CT) time(Metric.S02_03, l.getReviewerId(), day, clock.minutes(submitted, at));
                    RoleCode role = roles.get(l.getPerformerId());
                    Metric m = role == RoleCode.CT ? Metric.K02_02 : role == RoleCode.DES ? Metric.K03_02 : null;
                    if (first && m != null) add(m, l.getPerformerId(), day, ok ? 1 : 0, false);
                    first = false;
                    submitted = null;
                    passed = ok ? at : null;
                }
                case APPROVAL -> {
                    if (passed != null) time(Metric.S01_01, l.getReviewerId(), day, clock.minutes(passed, at));
                    passed = null;
                    if (l.getDecision() == Decision.APPROVED && "PRODUCT_LISTING".equals(t.getTaskType()) && roles.get(l.getPerformerId()) == RoleCode.WEB
                            && listed.add(t.getProductId() == null ? t.getId() : t.getProductId())) {
                        add(Metric.K05_01, l.getPerformerId(), day, 1, false);
                    }
                }
                default -> { }
            }
        }
        if (t.getStatus() != TaskStatus.QC_PENDING) return;
        if (passed != null) running(Metric.S01_01, t, t.getApproverId(), passed, clock.minutes(passed, now));
        else if (submitted != null && roles.get(t.getReviewerId()) == RoleCode.CT) running(Metric.S02_03, t, t.getReviewerId(), submitted, clock.minutes(submitted, now));
    }

    /** From the moment a person has work that can begin until they start it or say what stops them. */
    private void acceptance(WorkflowTask t, List<Span> spans, Instant due) {
        Instant since = null;
        UUID who = null;
        for (Span s : spans) {
            if (s.status() == TaskStatus.TODO) {
                if (since == null || !who.equals(s.assignee())) {
                    since = later(s.from(), due);
                    who = s.assignee();
                }
            } else if (s.status() == TaskStatus.BLOCKED && s.kind() != BlockedKind.EXTERNAL) {
                since = null;
            } else {
                if (since != null) time(Metric.S00_01, who, clock.day(s.from()), clock.minutes(since, s.from()));
                return;
            }
        }
        if (since != null) running(Metric.S00_01, t, who, since, clock.minutes(since, now));
    }

    /** Working time until the output first goes to QC. */
    private void production(Metric m, WorkflowTask t, List<Span> spans, Instant due) {
        double minutes = 0;
        for (Span s : spans) {
            if (s.status() == TaskStatus.TODO || s.status() == TaskStatus.IN_PROGRESS) {
                minutes += clock.minutes(later(s.from(), due), s.to() == null ? now : s.to());
            } else if (s.status() != TaskStatus.BLOCKED) {
                time(m, s.assignee(), clock.day(s.from()), minutes);
                return;
            }
        }
        if (t.getStatus() != TaskStatus.BLOCKED) running(m, t, t.getAssigneeId(), t.getCreatedAt(), minutes);
    }

    /** When the work could begin: planned and its predecessor approved; null while it cannot. */
    private Instant due(WorkflowTask t) {
        Instant start = clock.opening(t.getStartDate());
        if (t.getDependsOnId() == null) return start;
        WorkflowTask dep = tasks.get(t.getDependsOnId());
        if (dep == null || !dep.getStatus().ready()) return null;
        Instant ready = null;
        for (Span s : spans(dep)) {
            if (!s.status().ready()) ready = null;
            else if (ready == null) ready = s.from();
        }
        return ready == null ? start : later(start, ready);
    }

    /** Tasks from before the history was kept lack its beginning: their times would look too short. */
    private static boolean complete(WorkflowTask t, List<Span> spans) {
        return !spans.isEmpty() && !spans.getFirst().from().isAfter(t.getCreatedAt().plusSeconds(60));
    }

    private List<Span> spans(WorkflowTask t) {
        List<TaskEvent> list = events.getOrDefault(t.getId(), List.of());
        List<Span> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            TaskEvent e = list.get(i);
            out.add(new Span(e.getStatus(), e.getBlockedKind(), e.getAssigneeId(), e.getAt(), i + 1 < list.size() ? list.get(i + 1).getAt() : null));
        }
        return out;
    }

    private void time(Metric m, UUID person, LocalDate day, double minutes) {
        add(m, person, day, inUnit(m, minutes), false);
    }

    private void running(Metric m, WorkflowTask t, UUID person, Instant since, double minutes) {
        running.add(new Running(m, t, person, since, inUnit(m, minutes)));
    }

    private double inUnit(Metric m, double minutes) {
        return switch (m.unit()) {
            case HOURS -> minutes / 60;
            case DAYS -> minutes / clock.minutesPerDay();
            default -> minutes;
        };
    }

    private void add(Metric m, UUID person, LocalDate day, double value, boolean excluded) {
        observations.add(new Observation(m, person, day, value, excluded));
    }

    private static Instant later(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }
}
