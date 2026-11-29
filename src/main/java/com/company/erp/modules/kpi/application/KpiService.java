package com.company.erp.modules.kpi.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.access.MemberDirectory;
import com.company.erp.modules.employees.EmployeeAccess;
import com.company.erp.modules.employees.EmployeeDirectory;
import com.company.erp.modules.employees.EmployeeDirectory.EmployeeRef;
import com.company.erp.modules.kpi.domain.KpiCheckIn;
import com.company.erp.modules.kpi.domain.KpiGoal;
import com.company.erp.modules.kpi.repository.KpiCheckInRepository;
import com.company.erp.modules.kpi.repository.KpiGoalRepository;
import com.company.erp.modules.organization.DepartmentAccess.DepartmentFilter;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

/** KPI goals per employee and period. Employees can read their own goals and report progress on them. */
@Service
public class KpiService {

    private static final UUID NONE = new UUID(0, 0);

    public record GoalView(UUID id, UUID employeeId, String employeeCode, String employeeName, String period, String title,
            String description, String unit, BigDecimal target, BigDecimal actual, BigDecimal weight, String direction,
            String status, BigDecimal achievement, boolean canEdit, boolean canCheckIn, long version, Instant updatedAt) {
    }

    public record GoalCommand(UUID employeeId, String period, String title, String description, String unit,
            BigDecimal target, BigDecimal weight, KpiGoal.Direction direction, KpiGoal.Status status, Long version) {
    }

    public record CheckInView(UUID id, BigDecimal value, String note, UUID createdBy, String createdByName, Instant createdAt) {
    }

    public record ScoreRow(UUID employeeId, String employeeCode, String employeeName, int goals, BigDecimal totalWeight,
            BigDecimal score) {
    }

    public record MyKpi(String period, List<GoalView> goals, BigDecimal score) {
    }

    private final KpiGoalRepository goals;
    private final KpiCheckInRepository checkIns;
    private final EmployeeAccess employeeAccess;
    private final EmployeeDirectory employees;
    private final MemberDirectory members;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;

    public KpiService(KpiGoalRepository goals, KpiCheckInRepository checkIns, EmployeeAccess employeeAccess,
            EmployeeDirectory employees, MemberDirectory members, AccessControl access, AuditPublisher audit, Clock clock) {
        this.goals = goals;
        this.checkIns = checkIns;
        this.employeeAccess = employeeAccess;
        this.employees = employees;
        this.members = members;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<GoalView> list(String period, UUID employeeId, UUID departmentId, KpiGoal.Status status, Pageable pageable) {
        UUID companyId = access.requireCompanyId();
        if (employeeId != null) {
            EmployeeRef e = employeeAccess.load(employeeId);
            if (!employeeAccess.isSelf(e)) employeeAccess.require("kpi:read", e);
            var page = goals.search(companyId, period, e.id(), status, false, Set.of(NONE), pageable);
            return PageResponse.of(page, g -> view(g, Map.of(e.id(), e)));
        }
        DepartmentFilter filter = employeeAccess.requireAny("kpi:read");
        Map<UUID, EmployeeRef> visible = visible(companyId, filter, departmentId);
        boolean restrict = !filter.all() || departmentId != null;
        var page = goals.search(companyId, period, null, status, restrict, visible.isEmpty() ? Set.of(NONE) : visible.keySet(), pageable);
        Map<UUID, EmployeeRef> idx = restrict ? visible
                : employees.findAll(companyId, page.getContent().stream().map(KpiGoal::getEmployeeId).collect(Collectors.toSet()));
        return PageResponse.of(page, g -> view(g, idx));
    }

    @Transactional
    public GoalView create(GoalCommand cmd) {
        UUID companyId = access.requireCompanyId();
        EmployeeRef e = employeeAccess.load(cmd.employeeId());
        employeeAccess.require("kpi:create", e);
        if (employeeAccess.isSelf(e) && !access.has("kpi:create")) {
            // a department-scoped manager does not set their own targets
            throw ErpException.unprocessable("SELF_KPI_NOT_ALLOWED", "Your KPI goals are set by your manager or HR");
        }
        KpiGoal g = new KpiGoal(companyId, e.id(), CurrentUser.id());
        apply(g, cmd);
        goals.save(g);
        audit.record("kpi.goal_created", "kpi_goal", g.getId(), "Created KPI goal for " + e.fullName(),
                Map.of("employeeId", e.id().toString(), "period", g.getPeriod()));
        return view(g, Map.of(e.id(), e));
    }

    @Transactional
    public GoalView update(UUID id, GoalCommand cmd) {
        KpiGoal g = load(id);
        EmployeeRef e = employeeAccess.load(g.getEmployeeId());
        employeeAccess.require("kpi:update", e);
        if (cmd.version() == null || cmd.version().longValue() != g.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The goal was modified by someone else. Reload and try again.");
        }
        apply(g, cmd);
        goals.saveAndFlush(g);
        audit.record("kpi.goal_updated", "kpi_goal", g.getId(), "Updated KPI goal of " + e.fullName(),
                Map.of("employeeId", e.id().toString(), "status", g.getStatus().name()));
        return view(g, Map.of(e.id(), e));
    }

    @Transactional
    public void delete(UUID id) {
        KpiGoal g = load(id);
        EmployeeRef e = employeeAccess.load(g.getEmployeeId());
        employeeAccess.require("kpi:delete", e);
        goals.delete(g);
        audit.record("kpi.goal_deleted", "kpi_goal", g.getId(), "Deleted KPI goal of " + e.fullName(),
                Map.of("employeeId", e.id().toString()));
    }

    @Transactional
    public GoalView checkIn(UUID id, BigDecimal value, String note) {
        KpiGoal g = load(id);
        EmployeeRef e = employeeAccess.load(g.getEmployeeId());
        if (!employeeAccess.isSelf(e)) employeeAccess.require("kpi:update", e);
        if (g.getStatus() != KpiGoal.Status.ACTIVE) {
            throw ErpException.unprocessable("KPI_NOT_ACTIVE", "Progress can only be reported on active goals");
        }
        g.recordActual(value);
        goals.saveAndFlush(g);
        checkIns.save(new KpiCheckIn(g.getCompanyId(), g.getId(), value, note, CurrentUser.id(), clock.instant()));
        audit.record("kpi.check_in", "kpi_goal", g.getId(), "KPI progress reported for " + e.fullName(),
                Map.of("employeeId", e.id().toString()));
        return view(g, Map.of(e.id(), e));
    }

    @Transactional(readOnly = true)
    public List<CheckInView> history(UUID id) {
        KpiGoal g = load(id);
        EmployeeRef e = employeeAccess.load(g.getEmployeeId());
        if (!employeeAccess.isSelf(e)) employeeAccess.require("kpi:read", e);
        List<KpiCheckIn> list = checkIns.findByCompanyIdAndGoalIdOrderByCreatedAtDesc(g.getCompanyId(), g.getId());
        Map<UUID, MemberDirectory.MemberInfo> names = members.find(g.getCompanyId(),
                list.stream().map(KpiCheckIn::getCreatedBy).filter(java.util.Objects::nonNull).collect(Collectors.toSet()));
        return list.stream().map(c -> new CheckInView(c.getId(), c.getValue(), c.getNote(), c.getCreatedBy(),
                names.containsKey(c.getCreatedBy()) ? names.get(c.getCreatedBy()).fullName() : null, c.getCreatedAt())).toList();
    }

    @Transactional(readOnly = true)
    public List<ScoreRow> scores(String period, UUID departmentId) {
        requirePeriod(period);
        DepartmentFilter filter = employeeAccess.requireAny("kpi:read");
        UUID companyId = access.requireCompanyId();
        Map<UUID, EmployeeRef> visible = visible(companyId, filter, departmentId);
        if (visible.isEmpty()) return List.of();
        Map<UUID, List<KpiGoal>> byEmployee = goals.forPeriod(companyId, period, visible.keySet()).stream()
                .collect(Collectors.groupingBy(KpiGoal::getEmployeeId));
        List<ScoreRow> out = new ArrayList<>();
        byEmployee.forEach((employeeId, list) -> {
            EmployeeRef e = visible.get(employeeId);
            BigDecimal weight = list.stream().filter(KpiGoal::counts).map(KpiGoal::getWeight).reduce(BigDecimal.ZERO, BigDecimal::add);
            out.add(new ScoreRow(employeeId, e.code(), e.fullName(), list.size(), weight, KpiGoal.score(list)));
        });
        out.sort(Comparator.comparing(ScoreRow::employeeCode));
        return out;
    }

    @Transactional(readOnly = true)
    public MyKpi mine(String period) {
        requirePeriod(period);
        EmployeeRef me = employeeAccess.requireCurrentEmployee();
        List<KpiGoal> list = goals.findByCompanyIdAndEmployeeIdAndPeriodOrderByCreatedAtAsc(access.requireCompanyId(), me.id(), period);
        return new MyKpi(period, list.stream().map(g -> view(g, Map.of(me.id(), me))).toList(), KpiGoal.score(list));
    }

    // ----------------------------------------------------------------

    private void apply(KpiGoal g, GoalCommand cmd) {
        requirePeriod(cmd.period());
        g.update(cmd.period(), cmd.title(), cmd.description(), cmd.unit(), cmd.target(), cmd.weight(), cmd.direction(), cmd.status());
    }

    private static void requirePeriod(String period) {
        if (period == null || !period.matches("[0-9]{4}(-(Q[1-4]|0[1-9]|1[0-2]))?")) {
            throw ErpException.badRequest("INVALID_PERIOD", "Period must be YYYY, YYYY-MM or YYYY-Qn");
        }
    }

    private Map<UUID, EmployeeRef> visible(UUID companyId, DepartmentFilter filter, UUID departmentId) {
        Collection<UUID> departments = filter.all() ? null : filter.ids();
        if (departmentId != null) {
            if (!filter.allows(departmentId)) return new HashMap<>();
            departments = Set.of(departmentId);
        }
        return employees.list(companyId, departments).stream().collect(Collectors.toMap(EmployeeRef::id, e -> e));
    }

    private KpiGoal load(UUID id) {
        return goals.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("kpi_goal"));
    }

    private GoalView view(KpiGoal g, Map<UUID, EmployeeRef> idx) {
        EmployeeRef e = idx.get(g.getEmployeeId());
        boolean canEdit = e != null && employeeAccess.can("kpi:update", e);
        boolean canCheckIn = g.getStatus() == KpiGoal.Status.ACTIVE && (canEdit || (e != null && employeeAccess.isSelf(e)));
        return new GoalView(g.getId(), g.getEmployeeId(), e == null ? null : e.code(), e == null ? null : e.fullName(),
                g.getPeriod(), g.getTitle(), g.getDescription(), g.getUnit(), g.getTarget(), g.getActual(), g.getWeight(),
                g.getDirection().name(), g.getStatus().name(), g.achievement(), canEdit, canCheckIn,
                g.getVersion() == null ? 0 : g.getVersion(), g.getUpdatedAt());
    }
}
