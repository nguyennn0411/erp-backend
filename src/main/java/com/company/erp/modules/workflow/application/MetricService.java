package com.company.erp.modules.workflow.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.attendance.WorkCalendar;
import com.company.erp.modules.workflow.application.MetricCalculator.Observation;
import com.company.erp.modules.workflow.application.MetricCalculator.Running;
import com.company.erp.modules.workflow.domain.Department;
import com.company.erp.modules.workflow.domain.DetectedAt;
import com.company.erp.modules.workflow.domain.Issue;
import com.company.erp.modules.workflow.domain.LaunchDecision;
import com.company.erp.modules.workflow.domain.Metric;
import com.company.erp.modules.workflow.domain.Metric.Direction;
import com.company.erp.modules.workflow.domain.Metric.Unit;
import com.company.erp.modules.workflow.domain.MetricLog;
import com.company.erp.modules.workflow.domain.MetricSetting;
import com.company.erp.modules.workflow.domain.MetricStatus;
import com.company.erp.modules.workflow.domain.QcLog;
import com.company.erp.modules.workflow.domain.RoleCode;
import com.company.erp.modules.workflow.domain.Severity;
import com.company.erp.modules.workflow.domain.TaskEvent;
import com.company.erp.modules.workflow.domain.TaskStatus;
import com.company.erp.modules.workflow.domain.TeamMember;
import com.company.erp.modules.workflow.domain.WorkflowProduct;
import com.company.erp.modules.workflow.domain.WorkflowTask;
import com.company.erp.modules.workflow.repository.IssueRepository;
import com.company.erp.modules.workflow.repository.MetricLogRepository;
import com.company.erp.modules.workflow.repository.MetricSettingRepository;
import com.company.erp.modules.workflow.repository.QcLogRepository;
import com.company.erp.modules.workflow.repository.TaskEventRepository;
import com.company.erp.modules.workflow.repository.WorkflowProductRepository;
import com.company.erp.modules.workflow.repository.WorkflowTaskRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

/**
 * KPI and SLA by person and week (KPI-SLA-01). Weeks start on Monday; the running week and values from fewer than five cases do not
 * count towards the average. The director may approve a target after two valid weeks, until then it is a trial.
 */
@Service
public class MetricService {

    static final int WEEKS = 8;
    static final int MIN_SAMPLE = 5;
    static final int MIN_WEEKS = 2;

    public enum Outcome {
        MEET, BELOW, TRACK, NO_DATA
    }

    /** {@code excluded}: cases left out because others held the work up. {@code log}: only for values typed in. */
    public record RowView(LocalDate week, UUID userId, String name, double value, int sample, int excluded, boolean valid, LogView log) {
    }

    public record LogView(UUID id, String sourceRef, String note, String recordedBy, long version) {
    }

    public record MetricView(String code, boolean sla, RoleCode role, boolean team, Unit unit, Direction direction, boolean automatic, BigDecimal target,
            MetricStatus status, String approvedBy, Instant approvedAt, Long version, int validWeeks, Double average, Outcome outcome, boolean canApprove,
            List<RowView> rows) {
    }

    /** Work that waits longer than its SLA right now. */
    public record LateView(String code, UUID taskId, String number, String name, UUID userId, String person, double value, BigDecimal target) {
    }

    /** {@code all}: the viewer sees everybody, otherwise only the team's and their own values. */
    public record Board(List<LocalDate> weeks, int minSample, int minWeeks, boolean all, boolean canManage, boolean isDirector, List<MetricView> metrics,
            List<LateView> late) {
    }

    public record LogCommand(LocalDate week, UUID userId, BigDecimal value, int sample, String sourceRef, String note, Long version) {
    }

    /** A running clock beyond its target. */
    record Late(Running clock, BigDecimal target) {
    }

    private record Key(UUID person, LocalDate week) {
    }

    private record Value(double value, int sample, int excluded, MetricLog log) {
    }

    /** Everything measured since the first of the {@link #WEEKS} weeks, for all people. */
    private record Measured(Map<Metric, Map<Key, Value>> values, List<Running> running, LocalDate week) {
    }

    private final MetricSettingRepository settings;
    private final MetricLogRepository metricLogs;
    private final TaskEventRepository events;
    private final WorkflowTaskRepository tasks;
    private final WorkflowProductRepository products;
    private final QcLogRepository qcLogs;
    private final IssueRepository issues;
    private final TeamService team;
    private final WorkCalendar calendar;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;

    public MetricService(MetricSettingRepository settings, MetricLogRepository metricLogs, TaskEventRepository events, WorkflowTaskRepository tasks,
            WorkflowProductRepository products, QcLogRepository qcLogs, IssueRepository issues, TeamService team, WorkCalendar calendar, AccessControl access,
            AuditPublisher audit, Clock clock) {
        this.settings = settings;
        this.metricLogs = metricLogs;
        this.events = events;
        this.tasks = tasks;
        this.products = products;
        this.qcLogs = qcLogs;
        this.issues = issues;
        this.team = team;
        this.calendar = calendar;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    /** For the background alerts: everything that waits too long now. */
    @Transactional(readOnly = true)
    List<Late> late(UUID companyId) {
        return late(companyId, measure(companyId).running(), own(companyId));
    }

    @Transactional(readOnly = true)
    public Board board() {
        access.require("workflow:read");
        return board(access.requireCompanyId());
    }

    @Transactional
    public Board setTarget(String code, BigDecimal target, Long version) {
        access.require("workflow:manage");
        UUID companyId = access.requireCompanyId();
        Metric m = metric(code);
        MetricSetting s = setting(companyId, m, version);
        if (m.direction() == Direction.TRACK) throw ErpException.badRequest("METRIC_TRACK_ONLY", "This metric has no target");
        if (s.getStatus() == MetricStatus.APPROVED) throw ErpException.unprocessable("METRIC_APPROVED", "Reopen the metric before changing its target");
        if (target == null || target.signum() < 0) throw ErpException.badRequest("METRIC_NO_TARGET", "A target is required");
        requirePercent(m, target);
        BigDecimal before = s.getTarget();
        s.target(target);
        settings.saveAndFlush(s);
        audit.record("workflow_metric.target_set", "workflow_metric", m.code(), "Target of " + m.code(), Map.of("from", String.valueOf(before), "to", target.toPlainString()));
        return board(companyId);
    }

    /** Approving, and reopening or retiring an approved metric, is the director's decision. */
    @Transactional
    public Board setStatus(String code, MetricStatus next, Long version) {
        access.require("workflow:read");
        UUID companyId = access.requireCompanyId();
        Metric m = metric(code);
        MetricSetting s = setting(companyId, m, version);
        MetricStatus before = s.getStatus();
        if (next == before) throw ErpException.unprocessable("INVALID_STATUS", "The metric already has this status");
        if (next == MetricStatus.APPROVED || before == MetricStatus.APPROVED) {
            if (team.requireApprover(companyId).getRoleCode() != RoleCode.GD) throw ErpException.forbidden("METRIC_DIRECTOR_REQUIRED", "Only the director approves metrics");
        } else {
            access.require("workflow:manage");
        }
        if (next == MetricStatus.APPROVED) {
            if (before != MetricStatus.MEASURING) throw ErpException.unprocessable("METRIC_NOT_MEASURED", "Measure the metric first");
            if (validWeeks(measure(companyId).values().get(m), week(team.today(companyId))) < MIN_WEEKS) {
                throw ErpException.unprocessable("APPROVED_BEFORE_2_WEEKS", "At least two valid weeks are needed");
            }
            s.approve(CurrentUser.id(), clock.instant());
        } else {
            s.status(next);
        }
        settings.saveAndFlush(s);
        audit.record("workflow_metric.status_set", "workflow_metric", m.code(), m.code() + " is " + next, Map.of("from", before.name(), "to", next.name()));
        return board(companyId);
    }

    /** Records or corrects a weekly value the ERP cannot calculate. */
    @Transactional
    public Board log(String code, LogCommand c) {
        access.require("workflow:manage");
        UUID companyId = access.requireCompanyId();
        Metric m = metric(code);
        if (m.automatic()) throw ErpException.unprocessable("METRIC_AUTOMATIC", "The ERP calculates this metric");
        LocalDate current = week(team.today(companyId));
        if (c.week() == null || c.week().getDayOfWeek() != DayOfWeek.MONDAY || c.week().isAfter(current) || c.week().isBefore(current.minusWeeks(WEEKS))) {
            throw ErpException.badRequest("METRIC_WEEK", "Choose the Monday of one of the last weeks");
        }
        if (c.userId() == null || !team.index(companyId).containsKey(c.userId())) throw ErpException.badRequest("ASSIGNEE_NOT_IN_TEAM", "Unknown team member");
        requirePercent(m, c.value());
        MetricLog l = metricLogs.findByCompanyIdAndMetricAndWeekStartAndUserId(companyId, m, c.week(), c.userId()).orElse(null);
        if (l == null) {
            l = new MetricLog(companyId, m, c.week(), c.userId());
        } else if (c.version() == null) {
            throw ErpException.conflict("DUP_WEEK", "There is already a value for this person and week");
        } else if (c.version().longValue() != l.getVersion()) {
            throw modified();
        }
        l.record(c.value(), c.sample(), c.sourceRef(), c.note(), CurrentUser.id());
        metricLogs.saveAndFlush(l);
        audit.record("workflow_metric.logged", "workflow_metric", m.code(), m.code() + " of week " + c.week(),
                Map.of("userId", c.userId(), "value", c.value().toPlainString(), "sample", c.sample()));
        return board(companyId);
    }

    @Transactional
    public Board deleteLog(UUID id) {
        access.require("workflow:manage");
        UUID companyId = access.requireCompanyId();
        MetricLog l = metricLogs.findByIdAndCompanyId(id, companyId).orElseThrow(() -> ErpException.notFound("metric_log"));
        metricLogs.delete(l);
        metricLogs.flush();
        audit.record("workflow_metric.log_deleted", "workflow_metric", l.getMetric().code(), "Deleted " + l.getMetric().code() + " of week " + l.getWeekStart(),
                Map.of("userId", l.getUserId(), "value", l.getValue().toPlainString()));
        return board(companyId);
    }

    // ---------------------------------------------------------------- view

    private Board board(UUID companyId) {
        Measured measured = measure(companyId);
        Map<UUID, TeamMember> members = team.index(companyId);
        TeamMember me = members.get(CurrentUser.id());
        boolean manage = access.has("workflow:manage");
        boolean approver = me != null && me.mayApprove();
        boolean director = approver && me.getRoleCode() == RoleCode.GD;
        boolean all = manage || approver;
        Map<Metric, MetricSetting> own = own(companyId);

        Set<UUID> ids = new HashSet<>(members.keySet());
        measured.values().values().forEach(v -> v.forEach((k, x) -> {
            ids.add(k.person());
            if (x.log() != null) ids.add(x.log().getRecordedBy());
        }));
        own.values().forEach(s -> ids.add(s.getApprovedBy()));
        measured.running().forEach(r -> ids.add(r.person()));
        Map<UUID, String> names = team.names(companyId, new ArrayList<>(ids));

        List<MetricView> views = Stream.of(Metric.values()).map(m -> {
            MetricSetting s = own.getOrDefault(m, new MetricSetting(companyId, m));
            Map<Key, Value> values = measured.values().getOrDefault(m, Map.of()).entrySet().stream()
                    .filter(e -> all || m.team() || e.getKey().person().equals(CurrentUser.id())).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
            var counted = values.entrySet().stream().filter(e -> valid(e.getKey(), e.getValue(), measured.week())).toList();
            Double average = counted.isEmpty() ? null : round(counted.stream().mapToDouble(e -> e.getValue().value()).average().orElseThrow());
            int weeks = validWeeks(values, measured.week());
            Outcome outcome = m.direction() == Direction.TRACK ? Outcome.TRACK : average == null || s.getTarget() == null ? Outcome.NO_DATA
                    : m.meets(average, s.getTarget()) ? Outcome.MEET : Outcome.BELOW;
            List<RowView> rows = values.entrySet().stream().map(e -> row(e.getKey(), e.getValue(), names, measured.week()))
                    .sorted(Comparator.comparing(RowView::week).reversed().thenComparing(RowView::name, Comparator.nullsFirst(String::compareTo))).toList();
            return new MetricView(m.code(), m.sla(), m.role(), m.team(), m.unit(), m.direction(), m.automatic(), s.getTarget(), s.getStatus(),
                    names.get(s.getApprovedBy()), s.getApprovedAt(), own.containsKey(m) ? s.getVersion() : null, weeks, average, outcome,
                    director && s.getStatus() == MetricStatus.MEASURING && weeks >= MIN_WEEKS, rows);
        }).toList();

        List<LateView> late = late(companyId, measured.running(), own).stream().filter(l -> all || CurrentUser.id().equals(l.clock().person())).map(l -> {
            Running r = l.clock();
            return new LateView(r.metric().code(), r.task().getId(), r.task().getNumber(), r.task().getName(), r.person(), names.get(r.person()), round(r.value()),
                    l.target());
        }).sorted(Comparator.comparing((LateView l) -> l.target().signum() == 0 ? 0 : -l.value() / l.target().doubleValue())).toList();

        List<LocalDate> weeks = Stream.iterate(measured.week(), w -> w.minusWeeks(1)).limit(WEEKS + 1).toList();
        return new Board(weeks, MIN_SAMPLE, MIN_WEEKS, all, manage, director, views, late);
    }

    private Map<Metric, MetricSetting> own(UUID companyId) {
        return settings.findByCompanyId(companyId).stream().collect(Collectors.toMap(MetricSetting::getMetric, s -> s));
    }

    private static List<Late> late(UUID companyId, List<Running> running, Map<Metric, MetricSetting> own) {
        return running.stream().map(r -> {
            MetricSetting s = own.getOrDefault(r.metric(), new MetricSetting(companyId, r.metric()));
            return s.getStatus() == MetricStatus.RETIRED || s.getTarget() == null || r.value() <= s.getTarget().doubleValue() ? null : new Late(r, s.getTarget());
        }).filter(Objects::nonNull).toList();
    }

    private static RowView row(Key k, Value v, Map<UUID, String> names, LocalDate current) {
        MetricLog l = v.log();
        return new RowView(k.week(), k.person(), names.get(k.person()), round(v.value()), v.sample(), v.excluded(), valid(k, v, current),
                l == null ? null : new LogView(l.getId(), l.getSourceRef(), l.getNote(), names.get(l.getRecordedBy()), l.getVersion()));
    }

    private static boolean valid(Key k, Value v, LocalDate current) {
        return k.week().isBefore(current) && v.sample() >= MIN_SAMPLE;
    }

    private static int validWeeks(Map<Key, Value> values, LocalDate current) {
        return (int) values.entrySet().stream().filter(e -> valid(e.getKey(), e.getValue(), current)).map(e -> e.getKey().week()).distinct().count();
    }

    // ---------------------------------------------------------------- measuring

    private Measured measure(UUID companyId) {
        Instant now = clock.instant();
        LocalDate today = team.today(companyId);
        LocalDate current = week(today);
        LocalDate from = current.minusWeeks(WEEKS);
        WorkCalendar.Schedule schedule = calendar.schedule(companyId);
        Instant since = from.atStartOfDay(schedule.zone()).toInstant();
        Map<UUID, RoleCode> roles = team.index(companyId).values().stream().collect(Collectors.toMap(TeamMember::getUserId, TeamMember::getRoleCode));

        Set<UUID> ids = new HashSet<>(events.tasksSince(companyId, since));
        ids.addAll(qcLogs.tasksSince(companyId, since));
        tasks.findByCompanyIdAndStatusAndCompletedOnGreaterThanEqual(companyId, TaskStatus.DONE, from).forEach(t -> ids.add(t.getId()));
        tasks.findByCompanyIdAndStatusIn(companyId, EnumSet.complementOf(EnumSet.of(TaskStatus.DONE, TaskStatus.CANCELLED))).forEach(t -> ids.add(t.getId()));
        Map<UUID, WorkflowTask> all = new HashMap<>();
        tasks.findByCompanyIdAndIdIn(companyId, ids).forEach(t -> all.put(t.getId(), t));
        Set<UUID> before = all.values().stream().map(WorkflowTask::getDependsOnId).filter(d -> d != null && !all.containsKey(d)).collect(Collectors.toSet());
        tasks.findByCompanyIdAndIdIn(companyId, before).forEach(t -> all.put(t.getId(), t));
        Map<UUID, List<TaskEvent>> history = events.findByTaskIdInOrderByIdAsc(all.keySet()).stream().collect(Collectors.groupingBy(TaskEvent::getTaskId));
        Map<UUID, List<QcLog>> checks = qcLogs.findByTaskIdInOrderByCreatedAtAsc(ids).stream().collect(Collectors.groupingBy(QcLog::getTaskId));

        // an SLA may have begun before the first week, by at most the oldest event
        LocalDate oldest = history.values().stream().map(e -> LocalDate.ofInstant(e.getFirst().getAt(), schedule.zone())).min(Comparator.naturalOrder()).orElse(from);
        LocalDate first = oldest.isBefore(from) ? oldest : from;
        WorkClock work = new WorkClock(schedule, calendar.holidays(companyId, first, current.plusWeeks(1)));
        MetricCalculator calculator = new MetricCalculator(work, now, roles, all, history);
        ids.stream().map(all::get).filter(Objects::nonNull).sorted(Comparator.comparing(WorkflowTask::getNumber))
                .forEach(t -> calculator.task(t, checks.getOrDefault(t.getId(), List.of())));
        List<Issue> critical = issues.findByCompanyIdAndSeverity(companyId, Severity.CRITICAL);
        critical.forEach(i -> calculator.critical(i, today));

        Map<Metric, Map<Key, List<Observation>>> grouped = calculator.observations.stream().filter(o -> !o.day().isBefore(from))
                .collect(Collectors.groupingBy(Observation::metric, Collectors.groupingBy(o -> new Key(o.person(), week(o.day())))));
        Map<Metric, Map<Key, Value>> values = new EnumMap<>(Metric.class);
        grouped.forEach((m, byKey) -> byKey.forEach((k, list) -> {
            List<Observation> counted = list.stream().filter(o -> !o.excluded()).toList();
            LocalDate end = k.week().equals(current) ? today : k.week().plusDays(6);
            double value = m.unit() == Unit.PER_DAY ? (double) counted.size() / Math.max(1, work.days(k.week(), end))
                    : counted.stream().mapToDouble(Observation::value).average().orElse(0);
            values.computeIfAbsent(m, x -> new HashMap<>()).put(k, new Value(value, counted.size(), list.size() - counted.size(), null));
        }));
        values.put(Metric.K05_02, launchErrors(companyId, critical, roles, from, current, work));
        for (MetricLog l : metricLogs.findByCompanyIdAndWeekStartGreaterThanEqual(companyId, from)) {
            values.computeIfAbsent(l.getMetric(), x -> new HashMap<>()).put(new Key(l.getUserId(), l.getWeekStart()), new Value(l.getValue().doubleValue(), l.getSample(), 0, l));
        }
        return new Measured(values, calculator.running, current);
    }

    /** K05-02 also needs the weeks without errors: a value for each web colleague with products on sale, which are the sample. */
    private Map<Key, Value> launchErrors(UUID companyId, List<Issue> critical, Map<UUID, RoleCode> roles, LocalDate from, LocalDate current, WorkClock work) {
        Map<UUID, LocalDate> launched = products.findByCompanyIdOrderByCodeAsc(companyId).stream()
                .filter(p -> p.getLaunchDecision() == LaunchDecision.GO || p.getLaunchDecision() == LaunchDecision.GO_ORGANIC)
                .collect(Collectors.toMap(WorkflowProduct::getId, p -> work.day(p.getLaunchDecidedAt())));
        Map<Key, Value> out = new HashMap<>();
        if (launched.isEmpty()) return out;
        Map<UUID, WorkflowTask> web = tasks.findByCompanyIdAndProductIdIn(companyId, launched.keySet()).stream()
                .filter(t -> t.getDepartment() == Department.WEB && t.getStatus() != TaskStatus.CANCELLED && roles.get(t.getAssigneeId()) == RoleCode.WEB)
                .collect(Collectors.toMap(WorkflowTask::getId, t -> t));
        List<Issue> errors = critical.stream().filter(i -> i.getDetectedAt() == DetectedAt.POST_LAUNCH && web.containsKey(i.getTaskId())).toList();
        web.values().stream().collect(Collectors.groupingBy(WorkflowTask::getAssigneeId)).forEach((person, list) -> {
            for (LocalDate w = from; !w.isAfter(current); w = w.plusWeeks(1)) {
                LocalDate week = w;
                int onSale = (int) list.stream().map(WorkflowTask::getProductId).distinct().filter(p -> !launched.get(p).isAfter(week.plusDays(6))).count();
                long count = errors.stream().filter(i -> web.get(i.getTaskId()).getAssigneeId().equals(person) && week(i.getDetectedOn()).equals(week)).count();
                if (onSale > 0) out.put(new Key(person, week), new Value(count, onSale, 0, null));
            }
        });
        return out;
    }

    // ---------------------------------------------------------------- helpers

    private MetricSetting setting(UUID companyId, Metric m, Long version) {
        MetricSetting s = settings.findByCompanyIdAndMetric(companyId, m).orElse(null);
        if (!Objects.equals(s == null ? null : s.getVersion(), version)) throw modified();
        return s == null ? new MetricSetting(companyId, m) : s;
    }

    private static ErpException modified() {
        return ErpException.conflict("CONCURRENT_MODIFICATION", "Somebody else changed this. Reload and try again.");
    }

    private static Metric metric(String code) {
        return Metric.of(code).orElseThrow(() -> ErpException.notFound("metric"));
    }

    private static void requirePercent(Metric m, BigDecimal value) {
        if (m.unit() == Unit.PERCENT && value.compareTo(BigDecimal.ONE) > 0) throw ErpException.badRequest("PERCENT_OVER_100", "At most 100 %");
    }

    private static LocalDate week(LocalDate d) {
        return d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private static double round(double v) {
        return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }
}
