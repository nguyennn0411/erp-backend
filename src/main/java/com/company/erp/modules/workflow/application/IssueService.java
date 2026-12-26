package com.company.erp.modules.workflow.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.workflow.domain.Department;
import com.company.erp.modules.workflow.domain.DetectedAt;
import com.company.erp.modules.workflow.domain.ErrorCode;
import com.company.erp.modules.workflow.domain.Escalation;
import com.company.erp.modules.workflow.domain.Issue;
import com.company.erp.modules.workflow.domain.IssueStatus;
import com.company.erp.modules.workflow.domain.Severity;
import com.company.erp.modules.workflow.domain.TaskStatus;
import com.company.erp.modules.workflow.domain.TeamMember;
import com.company.erp.modules.workflow.domain.WorkflowTask;
import com.company.erp.modules.workflow.repository.IssueRepository;
import com.company.erp.modules.workflow.repository.WorkflowTaskRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.persistence.DocumentNumbers;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

/**
 * Issues and repair (F28, SYS-04): found in QC, at approval, when a hand-off is received or after launch. The owner repairs and
 * names the root cause; somebody else rechecks. Critical issues are escalated from the start and can never be waived.
 */
@Service
public class IssueService {

    static final Set<IssueStatus> OPEN = EnumSet.of(IssueStatus.OPEN, IssueStatus.IN_REPAIR, IssueStatus.READY_FOR_RECHECK, IssueStatus.ESCALATED);
    static final Set<Severity> BLOCKING = EnumSet.of(Severity.CRITICAL, Severity.MAJOR);
    private static final int LIMIT = 500;

    /** An error reported together with a check. */
    public record NewIssue(ErrorCode errorCode, Severity severity, String description) {
    }

    public record IssueCommand(UUID taskId, DetectedAt detectedAt, ErrorCode errorCode, Severity severity, String description, String asset,
            UUID ownerId, LocalDate dueDate) {
    }

    public record IssueView(UUID id, String number, UUID taskId, String taskNumber, String taskName, Department department, UUID handoffId, String asset,
            DetectedAt detectedAt, String detectedByName, LocalDate detectedOn, ErrorCode errorCode, Severity severity, String description,
            String rootCause, String repairAction, UUID ownerId, String ownerName, LocalDate dueDate, boolean overdue, long daysOpen,
            Escalation escalation, IssueStatus status, String recheckByName, LocalDate recheckOn, String recheckResult, LocalDate closedOn,
            String note, List<String> actions) {
    }

    private final IssueRepository issues;
    private final WorkflowTaskRepository tasks;
    private final WorkflowNotifier notify;
    private final TeamService team;
    private final DocumentNumbers numbers;
    private final AccessControl access;
    private final AuditPublisher audit;

    public IssueService(IssueRepository issues, WorkflowTaskRepository tasks, WorkflowNotifier notify, TeamService team, DocumentNumbers numbers, AccessControl access,
            AuditPublisher audit) {
        this.issues = issues;
        this.tasks = tasks;
        this.notify = notify;
        this.team = team;
        this.numbers = numbers;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<IssueView> list(boolean closed, UUID taskId, boolean mine) {
        access.require("workflow:read");
        UUID companyId = access.requireCompanyId();
        Set<IssueStatus> statuses = taskId != null ? EnumSet.allOf(IssueStatus.class) : closed ? EnumSet.of(IssueStatus.CLOSED, IssueStatus.WONT_FIX) : OPEN;
        return views(companyId, issues.search(companyId, statuses, taskId, mine ? CurrentUser.id() : null, PageRequest.of(0, LIMIT)));
    }

    /** Reports an error outside a check, e.g. after launch. */
    @Transactional
    public IssueView create(IssueCommand c) {
        access.require("workflow:update");
        UUID companyId = access.requireCompanyId();
        team.requireMember(companyId);
        WorkflowTask t = tasks.findByIdAndCompanyId(c.taskId(), companyId).orElseThrow(() -> ErpException.badRequest("TASK_NOT_FOUND", "Unknown task"));
        if (t.getStatus() == TaskStatus.CANCELLED) throw ErpException.badRequest("TASK_NOT_FOUND", "The task was cancelled");
        UUID ownerId = c.ownerId() == null ? t.getAssigneeId() : c.ownerId();
        if (!ownerId.equals(t.getAssigneeId())) {
            access.require("workflow:manage");
            requireInTeam(companyId, ownerId);
        }
        LocalDate today = team.today(companyId);
        Issue i = issues.saveAndFlush(new Issue(numbers.nextDaily(companyId, "ISS", today), t, null, null, c.asset(), c.detectedAt(), CurrentUser.id(), today,
                c.errorCode(), c.severity(), c.description(), ownerId, c.dueDate() == null ? today : c.dueDate()));
        record("reported", i, "Reported " + i.getNumber() + " on " + t.getNumber(), Map.of("severity", i.getSeverity().name(), "code", i.getErrorCode().name()));
        notify.issue("ISSUE_ASSIGNED", i, t, List.of(ownerId), i.getDescription());
        reportCritical(i, t);
        return view(i);
    }

    @Transactional
    public IssueView assign(UUID id, UUID ownerId, LocalDate dueDate) {
        access.require("workflow:manage");
        Issue i = lock(id);
        requireInTeam(i.getCompanyId(), ownerId);
        boolean changed = !i.getOwnerId().equals(ownerId);
        i.assign(ownerId, dueDate);
        if (changed) notify.issue("ISSUE_ASSIGNED", i, task(i), List.of(ownerId), i.getDescription());
        return saved("assigned", i, Map.of("ownerId", ownerId, "dueDate", dueDate.toString()));
    }

    @Transactional
    public IssueView start(UUID id) {
        Issue i = own(id);
        i.startRepair();
        return saved("repair_started", i, Map.of());
    }

    @Transactional
    public IssueView repaired(UUID id, String rootCause, String repairAction) {
        Issue i = own(id);
        i.repaired(rootCause, repairAction);
        WorkflowTask t = task(i);
        notify.issue("ISSUE_RECHECK", i, t, List.of(i.getDetectedBy().equals(i.getOwnerId()) ? t.getReviewerId() : i.getDetectedBy()), repairAction);
        return saved("repaired", i, Map.of());
    }

    @Transactional
    public IssueView recheck(UUID id, boolean passed, String note) {
        access.require("workflow:update");
        Issue i = lock(id);
        TeamMember me = team.requireMember(i.getCompanyId());
        if (i.getOwnerId().equals(me.getUserId())) throw ErpException.forbidden("SELF_RECHECK", "Somebody else has to recheck your repair");
        if (!mayRecheck(i, task(i), me)) {
            throw ErpException.forbidden("RECHECK_NOT_ALLOWED", "The person who found the issue, the task's reviewer or an approver rechecks it");
        }
        if (!passed && (note == null || note.isBlank())) throw ErpException.badRequest("NOTE_REQUIRED", "Say what is still wrong");
        i.recheck(passed, me.getUserId(), team.today(i.getCompanyId()), note);
        notify.issue(passed ? "ISSUE_CLOSED" : "ISSUE_REOPENED", i, task(i), List.of(i.getOwnerId()), passed ? i.getDescription() : note);
        return saved("rechecked", i, Map.of("result", passed ? "PASS" : "FAIL"));
    }

    @Transactional
    public IssueView escalate(UUID id, Escalation level, String reason) {
        access.require("workflow:update");
        Issue i = lock(id);
        team.requireMember(i.getCompanyId());
        i.escalate(level, reason);
        notify.issue("ISSUE_ESCALATED", i, task(i), notify.leaders(i.getCompanyId(), level), reason);
        return saved("escalated", i, Map.of("level", level.name(), "reason", reason.trim()));
    }

    @Transactional
    public IssueView wontFix(UUID id, String reason) {
        access.require("workflow:update");
        Issue i = lock(id);
        TeamMember me = team.requireApprover(i.getCompanyId());
        if (i.getOwnerId().equals(me.getUserId())) throw ErpException.forbidden("SELF_APPROVAL_FORBIDDEN", "Somebody else has to waive your issue");
        i.wontFix(reason, team.today(i.getCompanyId()));
        notify.issue("ISSUE_WAIVED", i, task(i), List.of(i.getOwnerId(), i.getDetectedBy()), reason);
        return saved("waived", i, Map.of("reason", reason.trim()));
    }

    // ---------------------------------------------------------------- used by tasks, hand-offs and the Go-Live gate

    /** Critical and major issues that still keep the output from being approved or accepted. */
    List<Issue> blocking(UUID taskId) {
        return issues.findByTaskIdAndStatusInAndSeverityIn(taskId, OPEN, BLOCKING);
    }

    List<String> openCritical(UUID productId) {
        return issues.numbersOfProduct(productId, Severity.CRITICAL, OPEN);
    }

    /** Records what a check found; the performer repairs it, at the latest by the task's deadline (today if that has passed). */
    void raise(WorkflowTask t, UUID qcLogId, UUID handoffId, DetectedAt at, List<NewIssue> found) {
        LocalDate today = team.today(t.getCompanyId());
        LocalDate due = t.getDeadline().isBefore(today) ? today : t.getDeadline();
        for (NewIssue n : found) {
            Issue i = issues.save(new Issue(numbers.nextDaily(t.getCompanyId(), "ISS", today), t, handoffId, qcLogId, null, at, CurrentUser.id(), today,
                    n.errorCode(), n.severity(), n.description(), t.getAssigneeId(), due));
            record("reported", i, "Reported " + i.getNumber() + " on " + t.getNumber(), Map.of("severity", i.getSeverity().name(), "code", i.getErrorCode().name()));
            reportCritical(i, t);
        }
        issues.flush();
    }

    List<IssueView> views(UUID companyId, Collection<Issue> list) {
        if (list.isEmpty()) return List.of();
        Map<UUID, WorkflowTask> ts = tasks.findByCompanyIdAndIdIn(companyId, list.stream().map(Issue::getTaskId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(WorkflowTask::getId, t -> t));
        Map<UUID, String> names = team.names(companyId, list.stream().flatMap(i -> Stream.of(i.getDetectedBy(), i.getOwnerId(),
                i.getRecheckBy() == null ? i.getOwnerId() : i.getRecheckBy())).toList());
        TeamMember me = team.index(companyId).get(CurrentUser.id());
        LocalDate today = team.today(companyId);
        return list.stream().map(i -> {
            WorkflowTask t = ts.get(i.getTaskId());
            boolean open = i.getStatus().open();
            return new IssueView(i.getId(), i.getNumber(), t.getId(), t.getNumber(), t.getName(), t.getDepartment(), i.getHandoffId(), i.getAsset(),
                    i.getDetectedAt(), names.get(i.getDetectedBy()), i.getDetectedOn(), i.getErrorCode(), i.getSeverity(), i.getDescription(),
                    i.getRootCause(), i.getRepairAction(), i.getOwnerId(), names.get(i.getOwnerId()), i.getDueDate(), open && i.getDueDate().isBefore(today),
                    java.time.temporal.ChronoUnit.DAYS.between(i.getDetectedOn(), open ? today : i.getClosedOn()), i.getEscalation(), i.getStatus(),
                    i.getRecheckBy() == null ? null : names.get(i.getRecheckBy()), i.getRecheckOn(), i.getRecheckResult(), i.getClosedOn(), i.getNote(),
                    actions(i, t, me));
        }).toList();
    }

    // ----------------------------------------------------------------

    private List<String> actions(Issue i, WorkflowTask t, TeamMember me) {
        List<String> out = new ArrayList<>();
        if (!i.getStatus().open()) return out;
        boolean work = access.has("workflow:update") && me != null && me.isActive();
        boolean mine = work && i.getOwnerId().equals(me.getUserId());
        boolean repairing = i.getStatus() != IssueStatus.READY_FOR_RECHECK;
        if (mine && repairing) out.add("REPAIRED");
        if (mine && (i.getStatus() == IssueStatus.OPEN || i.getStatus() == IssueStatus.ESCALATED)) out.add("START");
        if (work && !mine && !repairing && mayRecheck(i, t, me)) out.add("RECHECK");
        if (work && !(i.getStatus() == IssueStatus.ESCALATED && i.getEscalation() == Escalation.DIRECTOR)) out.add("ESCALATE");
        if (access.has("workflow:manage")) out.add("ASSIGN");
        if (work && !mine && me.mayApprove() && i.getSeverity() != Severity.CRITICAL) out.add("WONT_FIX");
        return out;
    }

    /** A critical issue is escalated from the start. The owner is told by the check that found it. */
    private void reportCritical(Issue i, WorkflowTask t) {
        if (i.getSeverity() == Severity.CRITICAL) notify.issue("ISSUE_ESCALATED", i, t, notify.leaders(i.getCompanyId(), Escalation.LEADER), i.getDescription());
    }

    private static boolean mayRecheck(Issue i, WorkflowTask t, TeamMember me) {
        return me.getUserId().equals(i.getDetectedBy()) || me.getUserId().equals(t.getReviewerId()) || me.mayApprove();
    }

    private void requireInTeam(UUID companyId, UUID userId) {
        TeamMember m = team.index(companyId).get(userId);
        if (m == null || !m.isActive()) throw ErpException.badRequest("ASSIGNEE_NOT_IN_TEAM", "The owner is not in the team");
    }

    private WorkflowTask task(Issue i) {
        return tasks.findByIdAndCompanyId(i.getTaskId(), i.getCompanyId()).orElseThrow();
    }

    private Issue lock(UUID id) {
        return issues.lock(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("issue"));
    }

    private Issue own(UUID id) {
        access.require("workflow:update");
        Issue i = lock(id);
        team.requireMember(i.getCompanyId());
        if (!i.getOwnerId().equals(CurrentUser.id())) throw ErpException.forbidden("NOT_ISSUE_OWNER", "Only the issue's owner can do this");
        return i;
    }

    private IssueView view(Issue i) {
        return views(i.getCompanyId(), List.of(i)).getFirst();
    }

    private IssueView saved(String action, Issue i, Map<String, Object> details) {
        issues.saveAndFlush(i);
        record(action, i, i.getNumber() + ": " + action.replace('_', ' '), details);
        return view(i);
    }

    private void record(String action, Issue i, String summary, Map<String, Object> details) {
        audit.record("workflow_issue." + action, "workflow_issue", i.getId(), summary, details);
    }
}
