package com.company.erp.modules.workflow.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.workflow.application.IssueService.NewIssue;
import com.company.erp.modules.workflow.domain.BlockedKind;
import com.company.erp.modules.workflow.domain.Decision;
import com.company.erp.modules.workflow.domain.Department;
import com.company.erp.modules.workflow.domain.DetectedAt;
import com.company.erp.modules.workflow.domain.Handoff;
import com.company.erp.modules.workflow.domain.HandoffCode;
import com.company.erp.modules.workflow.domain.HandoffStatus;
import com.company.erp.modules.workflow.domain.Issue;
import com.company.erp.modules.workflow.domain.IssueStatus;
import com.company.erp.modules.workflow.domain.QcLevel;
import com.company.erp.modules.workflow.domain.QcLog;
import com.company.erp.modules.workflow.domain.QcResult;
import com.company.erp.modules.workflow.domain.Severity;
import com.company.erp.modules.workflow.domain.TaskEvent;
import com.company.erp.modules.workflow.domain.TaskStatus;
import com.company.erp.modules.workflow.domain.TeamMember;
import com.company.erp.modules.workflow.domain.WorkflowProduct;
import com.company.erp.modules.workflow.domain.WorkflowTask;
import com.company.erp.modules.workflow.repository.HandoffRepository;
import com.company.erp.modules.workflow.repository.QcLogRepository;
import com.company.erp.modules.workflow.repository.TaskEventRepository;
import com.company.erp.modules.workflow.repository.WorkflowProductRepository;
import com.company.erp.modules.workflow.repository.WorkflowTaskRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.persistence.DocumentNumbers;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

/**
 * Tasks, QC and approval. The checks the F26 / F27 spreadsheets reported after the fact are refused here:
 * <ul>
 * <li>content, image, web and ads work cannot run before the product's C2 is complete (the task waits BLOCKED and is
 * released automatically); a task cannot start before the one it depends on is approved;</li>
 * <li>nobody reviews, approves or accepts their own work; reviewers and approvers need the matching team right;</li>
 * <li>an output needs a link, a version and a passed self-check before QC, a passed QC before approval;</li>
 * <li>errors become issues; nothing passes while a critical or major one is open;</li>
 * <li>publishing / launching ads needs the Go-Live confirmation of the product.</li>
 * </ul>
 */
@Service
public class WorkflowTaskService {

    public static final Set<String> TASK_TYPES = Set.of("PRODUCT_INTAKE", "RESEARCH", "STRATEGY", "COPY", "SCRIPT", "CREATIVE_BRIEF", "IMAGE",
            "VIDEO", "WEB_SETUP", "PRODUCT_LISTING", "WEB_PUBLISH", "TRACKING", "ADS_SETUP", "ADS_LAUNCH", "ADS_OPTIMIZE", "REPORT", "QC",
            "HANDOFF", "REPAIR", "DOCUMENT", "OTHER");
    private static final int BOARD_LIMIT = 500;
    private static final String WAITING_C2 = "Chờ C2 của sản phẩm (R&D chưa bàn giao đủ)";

    public record TaskCommand(Department department, UUID productId, String name, String sopRef, String taskType, String priority,
            UUID assigneeId, UUID reviewerId, UUID approverId, LocalDate startDate, LocalDate deadline, UUID dependsOnId, String notes,
            Long version) {
    }

    /** {@code actions}: what the current user may do now (the same checks run again when they do it). */
    public record TaskView(UUID id, String number, UUID productId, String productCode, String department, String name, String sopRef,
            String taskType, String priority, UUID assigneeId, String assigneeName, UUID reviewerId, String reviewerName, UUID approverId,
            String approverName, LocalDate startDate, LocalDate deadline, String deadlineFlag, String status, UUID dependsOnId,
            String dependsOnNumber, String dependsOnStatus, String blockedKind, String blockedReason, String outputLink, String outputVersion,
            String qcResult, int revisionCount, LocalDate completedOn, Boolean onTime, String notes, List<String> actions, long version) {
    }

    public record QcLogView(UUID id, String number, UUID taskId, String taskNumber, String taskName, String level, int attempt,
            String versionRef, String performerName, String reviewerName, String checklist, int critical, int major, int minor, String result,
            String decision, String comments, String evidence, Instant createdAt) {
    }

    public record TaskDetail(TaskView task, List<QcLogView> logs, List<TaskView> dependents) {
    }

    public record Queue(List<TaskView> toReview, List<TaskView> toApprove, List<TaskView> toReceive) {
    }

    public record SubmitCommand(String outputLink, String outputVersion, String checklist, int critical, int major, int minor, String comments) {
    }

    /** {@code issues}: the errors found; critical and major ones are never just counted. {@code minor}: small remarks that need no tracking. */
    public record CheckCommand(int minor, Decision decision, String checklist, String comments, String evidence, List<NewIssue> issues) {
    }

    /** Error counts of a check: what it found plus critical and major issues that are still open. */
    private record Counts(int critical, int major, int minor, List<String> texts) {

        QcResult result() {
            return QcResult.of(critical, major, minor);
        }
    }

    private final WorkflowTaskRepository tasks;
    private final WorkflowProductRepository products;
    private final QcLogRepository logs;
    private final TaskEventRepository events;
    private final HandoffRepository handoffs;
    private final IssueService issues;
    private final WorkflowNotifier notify;
    private final TeamService team;
    private final DocumentNumbers numbers;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;

    public WorkflowTaskService(WorkflowTaskRepository tasks, WorkflowProductRepository products, QcLogRepository logs, TaskEventRepository events,
            HandoffRepository handoffs, IssueService issues, WorkflowNotifier notify, TeamService team, DocumentNumbers numbers, AccessControl access, AuditPublisher audit, Clock clock) {
        this.tasks = tasks;
        this.products = products;
        this.logs = logs;
        this.events = events;
        this.handoffs = handoffs;
        this.issues = issues;
        this.notify = notify;
        this.team = team;
        this.numbers = numbers;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- reading

    /** Open work plus approved tasks by default; done / cancelled only when asked for by status. */
    @Transactional(readOnly = true)
    public List<TaskView> board(TaskStatus status, Department department, UUID productId, UUID personId, boolean overdue, String q) {
        access.require("workflow:read");
        UUID companyId = access.requireCompanyId();
        Set<TaskStatus> statuses = status != null ? EnumSet.of(status)
                : EnumSet.complementOf(EnumSet.of(TaskStatus.DONE, TaskStatus.CANCELLED));
        return views(companyId, tasks.board(companyId, statuses, department, productId, personId, overdue, team.today(companyId),
                q == null || q.isBlank() ? null : q.trim(), PageRequest.of(0, BOARD_LIMIT)));
    }

    @Transactional(readOnly = true)
    public TaskDetail get(UUID id) {
        access.require("workflow:read");
        UUID companyId = access.requireCompanyId();
        return detail(tasks.findByIdAndCompanyId(id, companyId).orElseThrow(() -> ErpException.notFound("task")));
    }

    /** What waits for a check: for me, or (all) for anybody. */
    @Transactional(readOnly = true)
    public Queue queue(boolean all) {
        access.require("workflow:read");
        UUID companyId = access.requireCompanyId();
        List<TaskView> open = views(companyId, tasks.findByCompanyIdAndStatusIn(companyId, EnumSet.of(TaskStatus.QC_PENDING, TaskStatus.APPROVED)))
                .stream().sorted(java.util.Comparator.comparing(TaskView::deadline).thenComparing(TaskView::number)).toList();
        return new Queue(
                open.stream().filter(t -> t.status().equals("QC_PENDING") && !t.qcResult().equals("PASS") && (all || t.actions().contains("QC"))).toList(),
                open.stream().filter(t -> t.status().equals("QC_PENDING") && t.qcResult().equals("PASS") && (all || t.actions().contains("APPROVE"))).toList(),
                open.stream().filter(t -> t.status().equals("APPROVED") && (all || t.actions().contains("RECEIVE"))).toList());
    }

    @Transactional(readOnly = true)
    public PageResponse<QcLogView> qcLogs(Pageable pageable) {
        access.require("workflow:read");
        UUID companyId = access.requireCompanyId();
        var page = logs.findByCompanyId(companyId, pageable);
        Map<UUID, QcLogView> views = logViews(companyId, page.getContent()).stream().collect(Collectors.toMap(QcLogView::id, v -> v));
        return PageResponse.of(page, l -> views.get(l.getId()));
    }

    // ---------------------------------------------------------------- assigning work

    @Transactional
    public TaskDetail create(TaskCommand c) {
        access.require("workflow:manage");
        return detail(add(access.requireCompanyId(), c, "TASK_ASSIGNED", null));
    }

    /** Creates a task and tells the assignee; the caller has checked the permission. */
    WorkflowTask add(UUID companyId, TaskCommand c, String notice, String noticeDetail) {
        if (c.department() == null) throw ErpException.badRequest("INVALID_DEPARTMENT", "Department is required");
        WorkflowProduct product = null;
        if (c.productId() != null) {
            product = products.lock(c.productId(), companyId).orElseThrow(() -> ErpException.badRequest("INVALID_PRODUCT", "Unknown product"));
        } else if (c.department().needsC2()) {
            throw ErpException.badRequest("PRODUCT_REQUIRED",
                    "Content, image, web and ads tasks belong to a product; use department SYS for shop-wide work");
        }
        validate(companyId, c, null);
        String prefix = "TSK-" + c.department().name();
        WorkflowTask t = new WorkflowTask(companyId, numbers.nextDaily(companyId, prefix, team.today(companyId)), c.department(), c.productId());
        apply(t, c);
        if (waitsForC2(t, product)) t.block(BlockedKind.C2, WAITING_C2);
        tasks.saveAndFlush(t);
        record("created", t, "Created task " + t.getNumber() + " " + t.getName(), Map.of("status", t.getStatus().name()));
        if (notice != null) notify.task(notice, t, List.of(t.getAssigneeId()), noticeDetail);
        return t;
    }

    /**
     * Open work from a spreadsheet, without a notice. It gets the status it had there only as far as the gates allow; a task that
     * may not run yet stays TODO or blocked.
     */
    WorkflowTask takeOver(UUID companyId, TaskCommand c, String ref, boolean started, String blockedReason) {
        WorkflowTask t = add(companyId, c, null, null);
        t.importedAs(ref);
        if (t.getStatus() == TaskStatus.TODO) {
            if (blockedReason != null) t.block(BlockedKind.EXTERNAL, blockedReason);
            else if (started && runnable(t)) t.start();
        }
        tasks.saveAndFlush(t);
        events.save(new TaskEvent(t, clock.instant()));
        return t;
    }

    private boolean runnable(WorkflowTask t) {
        try {
            requireRunnable(t);
            return true;
        } catch (ErpException e) {
            return false;
        }
    }

    @Transactional
    public TaskDetail update(UUID id, TaskCommand c) {
        access.require("workflow:manage");
        WorkflowTask t = lock(id);
        if (c.version() == null || c.version().longValue() != t.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The task was modified by someone else. Reload and try again.");
        }
        if (!t.getStatus().active()) throw ErpException.unprocessable("INVALID_STATUS", "An approved, finished or cancelled task cannot be edited");
        if (t.getStatus() == TaskStatus.QC_PENDING && !t.getAssigneeId().equals(c.assigneeId())) {
            throw ErpException.unprocessable("INVALID_STATUS", "The assignee cannot change while the output is being checked");
        }
        if (t.getBlockedKind() == BlockedKind.TASK && c.dependsOnId() == null) {
            throw ErpException.badRequest("BLOCKED_NO_DEPENDENCY", "Unblock the task before removing the task it waits for");
        }
        validate(t.getCompanyId(), c, t);
        UUID assignee = t.getAssigneeId();
        UUID reviewer = t.getReviewerId();
        UUID approver = t.getApproverId();
        LocalDate deadline = t.getDeadline();
        apply(t, c);
        tasks.saveAndFlush(t);
        record("updated", t, "Updated task " + t.getNumber(), Map.of("assigneeId", t.getAssigneeId(), "deadline", t.getDeadline().toString()));
        if (!t.getAssigneeId().equals(assignee)) notify.task("TASK_ASSIGNED", t, List.of(t.getAssigneeId()), null);
        else if (!t.getDeadline().equals(deadline)) notify.task("TASK_RESCHEDULED", t, List.of(assignee), null);
        if (t.getStatus() == TaskStatus.QC_PENDING) {
            boolean passed = "PASS".equals(t.getQcResult());
            if (!passed && !t.getReviewerId().equals(reviewer)) notify.task("QC_REQUESTED", t, List.of(t.getReviewerId()), t.getOutputVersion());
            if (passed && !java.util.Objects.equals(t.getApproverId(), approver)) notify.task("APPROVAL_REQUESTED", t, notify.approvers(t), t.getOutputVersion());
        }
        return detail(t);
    }

    @Transactional
    public TaskDetail cancel(UUID id, String reason) {
        access.require("workflow:manage");
        requireText(reason, "REASON_REQUIRED", "A reason is required");
        WorkflowTask t = lock(id);
        List<String> waiting = tasks.findByCompanyIdAndDependsOnIdOrderByNumberAsc(t.getCompanyId(), t.getId()).stream()
                .filter(d -> d.getStatus().active()).map(WorkflowTask::getNumber).toList();
        if (!waiting.isEmpty()) {
            throw ErpException.unprocessable("HAS_DEPENDENTS", "Other tasks wait for this one: " + String.join(", ", waiting));
        }
        Set<UUID> concerned = new HashSet<>(List.of(t.getAssigneeId()));
        if (t.getStatus() == TaskStatus.QC_PENDING) concerned.add(t.getReviewerId());
        for (Handoff h : handoffs.findByTaskIdInOrderByAttemptAsc(Set.of(t.getId()))) {
            if (h.getStatus() != HandoffStatus.SENT) continue;
            h.withdraw();
            concerned.add(h.getReceiverId());
        }
        t.cancel(reason);
        tasks.saveAndFlush(t);
        record("cancelled", t, "Cancelled task " + t.getNumber(), Map.of("reason", reason.trim()));
        notify.task("TASK_CANCELLED", t, concerned, reason);
        return detail(t);
    }

    // ---------------------------------------------------------------- doing the work (assignee)

    @Transactional
    public TaskDetail start(UUID id) {
        WorkflowTask t = own(id);
        requireRunnable(t);
        t.start();
        return saved("started", t, "Started " + t.getNumber(), Map.of());
    }

    /** Hands the output to QC, with the performer's own check (a critical or major error must be fixed first). */
    @Transactional
    public TaskDetail submit(UUID id, SubmitCommand c) {
        WorkflowTask t = own(id);
        requireText(c.outputLink(), "NO_OUTPUT_LINK", "Link the output before sending it to QC");
        if (c.outputVersion() == null || !c.outputVersion().trim().matches("V\\d[\\w.]*")) {
            throw ErpException.badRequest("BAD_VERSION", "The version starts with V, e.g. V01 or V1.0");
        }
        requireRunnable(t);
        if (c.critical() + c.major() > 0) {
            throw ErpException.unprocessable("SELF_QC_FAILED", "Fix the critical and major errors before sending the output to QC");
        }
        List<String> broken = issues.blocking(t.getId()).stream().filter(i -> i.getStatus() != IssueStatus.READY_FOR_RECHECK).map(Issue::getNumber).toList();
        if (!broken.isEmpty()) {
            throw ErpException.unprocessable("ISSUES_NOT_REPAIRED", "Report the repair (root cause and fix) first: " + String.join(", ", broken));
        }
        t.submit(c.outputLink(), c.outputVersion());
        log(t, QcLevel.SELF_QC, new Counts(0, 0, c.minor(), List.of()), new CheckCommand(c.minor(), null, c.checklist(), c.comments(), null, List.of()));
        notify.task("QC_REQUESTED", t, List.of(t.getReviewerId()), t.getOutputVersion());
        return saved("submitted", t, "Sent " + t.getNumber() + " " + t.getOutputVersion() + " to QC", Map.of("version", t.getOutputVersion()));
    }

    @Transactional
    public TaskDetail block(UUID id, BlockedKind kind, String reason, UUID dependsOnId) {
        WorkflowTask t = lock(id);
        if (!t.getAssigneeId().equals(CurrentUser.id())) access.require("workflow:manage");
        else access.require("workflow:update");
        requireText(reason, "BLOCKED_NO_REASON", "Say why the task is blocked");
        if (kind == null || kind == BlockedKind.C2) throw ErpException.badRequest("INVALID_BLOCK", "C2 blocks are set by the system");
        if (kind == BlockedKind.TASK) {
            UUID dep = dependsOnId == null ? t.getDependsOnId() : dependsOnId;
            if (dep == null) throw ErpException.badRequest("BLOCKED_NO_DEPENDENCY", "Choose the task this one waits for");
            WorkflowTask on = dependency(t.getCompanyId(), dep, t.getId());
            if (on.getStatus().ready()) throw ErpException.unprocessable("DEP_ALREADY_READY", on.getNumber() + " is already approved");
            t.edit(t.getName(), t.getSopRef(), t.getTaskType(), t.getPriority(), t.getAssigneeId(), t.getReviewerId(), t.getApproverId(),
                    t.getStartDate(), t.getDeadline(), dep, t.getNotes());
        }
        t.block(kind, reason);
        Set<UUID> concerned = notify.coordinators(t.getCompanyId());
        concerned.add(t.getAssigneeId());
        notify.task("TASK_BLOCKED", t, concerned, reason);
        return saved("blocked", t, "Blocked " + t.getNumber(), Map.of("kind", kind.name(), "reason", reason.trim()));
    }

    @Transactional
    public TaskDetail unblock(UUID id) {
        WorkflowTask t = lock(id);
        if (!t.getAssigneeId().equals(CurrentUser.id())) access.require("workflow:manage");
        else access.require("workflow:update");
        if (t.getBlockedKind() == BlockedKind.C2) {
            throw ErpException.unprocessable("C2_NOT_COMPLETE", "The task is released automatically when C2 is approved");
        }
        if (t.getBlockedKind() == BlockedKind.TASK) requireDependencyReady(t);
        release(t);
        if (t.getStatus() != TaskStatus.BLOCKED) notify.task("TASK_UNBLOCKED", t, List.of(t.getAssigneeId()), null);
        return saved("unblocked", t, "Unblocked " + t.getNumber(), Map.of());
    }

    // ---------------------------------------------------------------- checking the work

    /** QC by the assigned reviewer. The result follows from the error counts; a failure sends the task back for revision. */
    @Transactional
    public TaskDetail review(UUID id, CheckCommand c) {
        access.require("workflow:update");
        WorkflowTask t = lock(id);
        TeamMember me = team.requireMember(t.getCompanyId());
        notPerformer(t, "SELF_REVIEW", "You cannot QC your own work");
        if (!t.getReviewerId().equals(me.getUserId()) || !me.mayReview(t.getSopRef())) {
            throw ErpException.forbidden("REVIEWER_NOT_ALLOWED", "Only the assigned reviewer can QC this task");
        }
        require(t, TaskStatus.QC_PENDING);
        if ("PASS".equals(t.getQcResult())) throw ErpException.unprocessable("INVALID_STATUS", "This version already passed QC");
        Counts counts = count(t, c);
        QcResult result = counts.result();
        UUID log = log(t, QcLevel.LEADER_QC, counts, new CheckCommand(c.minor(), null, c.checklist(), c.comments(), c.evidence(), c.issues()));
        issues.raise(t, log, null, DetectedAt.LEADER_QC, found(c));
        if (result == QcResult.FAIL) {
            t.sentBack(true);
            notify.task("TASK_RETURNED", t, List.of(t.getAssigneeId()), explain(c, counts));
        } else {
            t.qcPassed();
            notify.task("APPROVAL_REQUESTED", t, notify.approvers(t), t.getOutputVersion());
        }
        return saved("qc_checked", t, "QC " + result.name() + " for " + t.getNumber(), Map.of("result", result.name()));
    }

    @Transactional
    public TaskDetail decide(UUID id, CheckCommand c) {
        access.require("workflow:update");
        WorkflowTask t = lock(id);
        notPerformer(t, "SELF_APPROVAL_FORBIDDEN", "You cannot approve your own work");
        TeamMember me = team.requireApprover(t.getCompanyId());
        if (t.getApproverId() != null && !t.getApproverId().equals(me.getUserId())) {
            throw ErpException.forbidden("APPROVER_REQUIRED", "Another approver was assigned to this task");
        }
        require(t, TaskStatus.QC_PENDING);
        if (!"PASS".equals(t.getQcResult())) throw ErpException.unprocessable("NO_QC_PASS", "The output has not passed QC yet");
        if (c.decision() == null) throw ErpException.badRequest("NO_DECISION", "A decision is required");
        Counts counts = count(t, c);
        QcResult result = counts.result();
        if (c.decision() == Decision.APPROVED) {
            if (result == QcResult.FAIL) throw ErpException.unprocessable("APPROVED_WITH_CRITICAL_MAJOR", "Critical or major errors cannot be approved");
            requireC2(t);
            if ("WEB_PUBLISH".equals(t.getTaskType())) requireGoLive(t, false);
        } else {
            requireText(c.comments(), "NOTE_REQUIRED", "Explain the decision");
        }
        issues.raise(t, log(t, QcLevel.APPROVAL, counts, c), null, DetectedAt.APPROVAL, found(c));
        switch (c.decision()) {
            case APPROVED -> t.approved(me.getUserId());
            case REVISION_REQUIRED, REJECTED -> t.sentBack(false);
            case ON_HOLD -> t.block(BlockedKind.EXTERNAL, c.comments());
        }
        notify.task(switch (c.decision()) {
            case APPROVED -> "TASK_APPROVED";
            case REVISION_REQUIRED, REJECTED -> "TASK_RETURNED";
            case ON_HOLD -> "TASK_BLOCKED";
        }, t, List.of(t.getAssigneeId()), c.decision() == Decision.APPROVED ? null : explain(c, counts));
        TaskDetail d = saved("decided", t, c.decision().name() + " " + t.getNumber(), Map.of("decision", c.decision().name()));
        if (t.getStatus() == TaskStatus.APPROVED) releaseDependents(t);
        return d;
    }

    /** Internal acceptance of an output that goes to no other department: confirms it (DONE) or sends it back. */
    @Transactional
    public TaskDetail receive(UUID id, CheckCommand c) {
        access.require("workflow:update");
        WorkflowTask t = lock(id);
        team.requireMember(t.getCompanyId());
        notPerformer(t, "SELF_REVIEW", "Someone else has to confirm receiving your output");
        require(t, TaskStatus.APPROVED);
        if (c.decision() != Decision.APPROVED && c.decision() != Decision.REVISION_REQUIRED) {
            throw ErpException.badRequest("NO_DECISION", "Accept the output or ask for a revision");
        }
        if (!latest(handoffs.findByTaskIdInOrderByAttemptAsc(Set.of(t.getId()))).isEmpty()) {
            throw ErpException.unprocessable("USE_HANDOFF", "The output was handed to other departments; each of them confirms its own receipt");
        }
        receipt(t, c, null);
        if (c.decision() == Decision.APPROVED) t.done(team.today(t.getCompanyId()));
        else t.sentBack(false);
        boolean accepted = c.decision() == Decision.APPROVED;
        notify.task(accepted ? "TASK_DONE" : "TASK_RETURNED", t, List.of(t.getAssigneeId()), accepted ? null : explain(c, null));
        return saved("received", t, (c.decision() == Decision.APPROVED ? "Accepted " : "Returned ") + t.getNumber(),
                Map.of("decision", c.decision().name()));
    }

    // ---------------------------------------------------------------- receipt of hand-offs (called by HandoffService)

    /** Writes the F27 RECEIVER_ACCEPTANCE record and the issues found; returns the id of the record. */
    UUID receipt(WorkflowTask t, CheckCommand c, UUID handoffId) {
        Counts counts = count(t, c);
        boolean fail = counts.result() == QcResult.FAIL;
        if (c.decision() == Decision.APPROVED && fail) {
            throw ErpException.unprocessable("APPROVED_WITH_CRITICAL_MAJOR", "Critical or major errors cannot be accepted");
        }
        if (c.decision() != Decision.APPROVED && !fail) {
            if (handoffId != null) throw ErpException.badRequest("RETURN_NEEDS_ISSUE", "Report at least one critical or major error when returning a hand-off");
            requireText(c.comments(), "NOTE_REQUIRED", "Explain what has to change");
        }
        UUID log = log(t, QcLevel.RECEIVER_ACCEPTANCE, counts, c);
        issues.raise(t, log, handoffId, DetectedAt.HANDOFF, found(c));
        return log;
    }

    /** DONE once every department the output went to has confirmed the current version. */
    void closeIfHandedOver(WorkflowTask t) {
        List<Handoff> last = latest(handoffs.findByTaskIdInOrderByAttemptAsc(Set.of(t.getId())));
        if (last.isEmpty() || last.stream().anyMatch(h -> h.getStatus() != HandoffStatus.ACCEPTED)) return;
        t.done(team.today(t.getCompanyId()));
        tasks.saveAndFlush(t);
        record("received", t, t.getNumber() + " accepted by every receiving department", Map.of("decision", Decision.APPROVED.name()));
        notify.task("TASK_DONE", t, List.of(t.getAssigneeId()), null);
    }

    /** Back to the sender; departments that already had this version get the repaired one again. */
    void returnedByReceiver(WorkflowTask t) {
        for (Handoff h : handoffs.findByTaskIdInOrderByAttemptAsc(Set.of(t.getId()))) {
            HandoffStatus before = h.getStatus();
            h.supersede();
            if (h.getStatus() != before) notify.handoff("HANDOFF_SUPERSEDED", h, t, List.of(h.getReceiverId()), null);
        }
        t.sentBack(false);
        tasks.saveAndFlush(t);
        record("received", t, "Returned " + t.getNumber(), Map.of("decision", Decision.REVISION_REQUIRED.name()));
    }

    /** The current attempt per receiving department (input ordered by attempt); withdrawn ones no longer count. */
    static List<Handoff> latest(List<Handoff> list) {
        Map<String, Handoff> last = new java.util.LinkedHashMap<>();
        for (Handoff h : list) last.put(h.getTaskId() + "/" + h.getCode() + "/" + h.getToDepartment(), h);
        return last.values().stream().filter(h -> h.getStatus() != HandoffStatus.WITHDRAWN).toList();
    }

    // ---------------------------------------------------------------- C2 gate (called by WorkflowProductService)

    /** Releases what waited for C2; returns the people whose work can go on. */
    Set<UUID> onC2Complete(WorkflowProduct p) {
        Set<UUID> people = new HashSet<>();
        for (WorkflowTask t : tasks.findByCompanyIdAndProductIdOrderByNumberAsc(p.getCompanyId(), p.getId())) {
            if (t.getBlockedKind() != BlockedKind.C2) continue;
            t.unblock();
            tasks.save(t);
            record("unblocked", t, "Released " + t.getNumber() + ": C2 complete", Map.of());
            people.add(t.getAssigneeId());
        }
        tasks.flush();
        return people;
    }

    /** Stops running work; returns the people affected. */
    Set<UUID> onC2Reopened(WorkflowProduct p) {
        Set<UUID> people = new HashSet<>();
        for (WorkflowTask t : tasks.findByCompanyIdAndProductIdOrderByNumberAsc(p.getCompanyId(), p.getId())) {
            if (!t.getDepartment().needsC2() || !t.getStatus().active() || t.getStatus() == TaskStatus.BLOCKED) continue;
            t.block(BlockedKind.C2, WAITING_C2);
            tasks.save(t);
            record("blocked", t, "Blocked " + t.getNumber() + ": C2 reopened", Map.of("kind", "C2"));
            people.add(t.getAssigneeId());
        }
        tasks.flush();
        return people;
    }

    List<TaskView> views(UUID companyId, Collection<WorkflowTask> list) {
        if (list.isEmpty()) return List.of();
        Map<UUID, WorkflowProduct> ps = productIndex(companyId, list);
        Map<UUID, WorkflowTask> deps = taskIndex(companyId, list.stream().map(WorkflowTask::getDependsOnId));
        Map<UUID, String> names = team.names(companyId, list.stream().flatMap(t -> Stream.of(t.getAssigneeId(), t.getReviewerId(),
                t.getApproverId() == null ? t.getAssigneeId() : t.getApproverId())).distinct().toList());
        TeamMember me = team.index(companyId).get(CurrentUser.id());
        LocalDate today = team.today(companyId);
        Set<UUID> approved = list.stream().filter(t -> t.getStatus() == TaskStatus.APPROVED).map(WorkflowTask::getId).collect(Collectors.toSet());
        Set<UUID> handedOver = approved.isEmpty() ? Set.of()
                : latest(handoffs.findByTaskIdInOrderByAttemptAsc(approved)).stream().map(Handoff::getTaskId).collect(Collectors.toSet());
        return list.stream().map(t -> {
            WorkflowProduct p = t.getProductId() == null ? null : ps.get(t.getProductId());
            WorkflowTask dep = t.getDependsOnId() == null ? null : deps.get(t.getDependsOnId());
            String flag = !t.getStatus().active() && t.getStatus() != TaskStatus.APPROVED ? null
                    : t.getDeadline().isBefore(today) ? "OVERDUE" : !t.getDeadline().isAfter(today.plusDays(1)) ? "DUE_SOON" : null;
            return new TaskView(t.getId(), t.getNumber(), t.getProductId(), p == null ? null : p.getCode(), t.getDepartment().name(), t.getName(),
                    t.getSopRef(), t.getTaskType(), t.getPriority(), t.getAssigneeId(), names.get(t.getAssigneeId()), t.getReviewerId(),
                    names.get(t.getReviewerId()), t.getApproverId(), t.getApproverId() == null ? null : names.get(t.getApproverId()),
                    t.getStartDate(), t.getDeadline(), flag, t.getStatus().name(), t.getDependsOnId(), dep == null ? null : dep.getNumber(),
                    dep == null ? null : dep.getStatus().name(), t.getBlockedKind() == null ? null : t.getBlockedKind().name(), t.getBlockedReason(),
                    t.getOutputLink(), t.getOutputVersion(), t.getQcResult(), t.getRevisionCount(), t.getCompletedOn(),
                    t.getCompletedOn() == null ? null : !t.getCompletedOn().isAfter(t.getDeadline()), t.getNotes(), actions(t, p, dep, me, handedOver.contains(t.getId())),
                    t.getVersion() == null ? 0 : t.getVersion());
        }).toList();
    }

    // ---------------------------------------------------------------- rules

    private List<String> actions(WorkflowTask t, WorkflowProduct p, WorkflowTask dep, TeamMember me, boolean handedOver) {
        List<String> out = new ArrayList<>();
        boolean manage = access.has("workflow:manage");
        boolean work = access.has("workflow:update") && me != null && me.isActive();
        boolean mine = me != null && t.getAssigneeId().equals(me.getUserId());
        TaskStatus s = t.getStatus();
        boolean runnable = !waitsForC2(t, p) && (dep == null || dep.getStatus().ready());
        if (work && mine && s == TaskStatus.TODO && runnable && !("ADS_LAUNCH".equals(t.getTaskType()) && (p == null || !p.isAdsEligible()))) out.add("START");
        if (work && mine && (s == TaskStatus.IN_PROGRESS || s == TaskStatus.REVISION)) out.add("SUBMIT");
        if ((manage || work && mine) && s.active()) out.add(s == TaskStatus.BLOCKED ? "UNBLOCK" : "BLOCK");
        if (t.getBlockedKind() == BlockedKind.C2 || t.getBlockedKind() == BlockedKind.TASK && !runnable) out.remove("UNBLOCK");
        boolean passed = "PASS".equals(t.getQcResult());
        if (work && !mine && s == TaskStatus.QC_PENDING && !passed && t.getReviewerId().equals(me.getUserId()) && me.mayReview(t.getSopRef())) out.add("QC");
        if (work && !mine && s == TaskStatus.QC_PENDING && passed && me.mayApprove()
                && (t.getApproverId() == null || t.getApproverId().equals(me.getUserId()))) out.add("APPROVE");
        if (work && (mine || manage) && s == TaskStatus.APPROVED && HandoffCode.existsFrom(t.getDepartment())) out.add("HANDOFF");
        if (work && !mine && s == TaskStatus.APPROVED && !handedOver) out.add("RECEIVE");
        if (manage && s.active()) out.add("EDIT");
        if (manage && s != TaskStatus.DONE && s != TaskStatus.CANCELLED) out.add("CANCEL");
        return out;
    }

    private void validate(UUID companyId, TaskCommand c, WorkflowTask existing) {
        requireText(c.name(), "MISSING_REQUIRED", "Task name is required");
        requireText(c.sopRef(), "MISSING_REQUIRED", "SOP reference is required");
        if (!TASK_TYPES.contains(c.taskType())) throw ErpException.badRequest("INVALID_TASK_TYPE", "Unknown task type");
        if (c.startDate() == null || c.deadline() == null || c.assigneeId() == null || c.reviewerId() == null) {
            throw ErpException.badRequest("MISSING_REQUIRED", "Assignee, reviewer, start date and deadline are required");
        }
        if (c.deadline().isBefore(c.startDate())) throw ErpException.badRequest("DEADLINE_BEFORE_START", "The deadline is before the start date");
        Map<UUID, TeamMember> members = team.index(companyId);
        TeamMember assignee = members.get(c.assigneeId());
        if (assignee == null || !assignee.isActive()) throw ErpException.badRequest("ASSIGNEE_NOT_IN_TEAM", "The assignee is not in the team");
        if (c.reviewerId().equals(c.assigneeId())) throw ErpException.badRequest("SELF_REVIEW", "The reviewer must be someone else");
        TeamMember reviewer = members.get(c.reviewerId());
        if (reviewer == null || !reviewer.mayReview(c.sopRef())) {
            throw ErpException.badRequest("REVIEWER_NOT_ALLOWED", "This person may not QC work under " + c.sopRef());
        }
        if (c.approverId() != null) {
            if (c.approverId().equals(c.assigneeId())) throw ErpException.badRequest("SELF_APPROVAL_FORBIDDEN", "The approver must be someone else");
            TeamMember approver = members.get(c.approverId());
            if (approver == null || !approver.mayApprove()) throw ErpException.badRequest("APPROVER_REQUIRED", "This person has no approval right");
        } else if (members.values().stream().noneMatch(m -> m.mayApprove() && !m.getUserId().equals(c.assigneeId()))) {
            throw ErpException.unprocessable("NO_INDEPENDENT_APPROVER", "Nobody else in the team can approve this person's work");
        }
        if (c.dependsOnId() != null) {
            WorkflowTask dep = dependency(companyId, c.dependsOnId(), existing == null ? null : existing.getId());
            if (existing != null && existing.getStatus() != TaskStatus.TODO && existing.getStatus() != TaskStatus.BLOCKED && !dep.getStatus().ready()
                    && !dep.getId().equals(existing.getDependsOnId())) {
                throw ErpException.unprocessable("DEP_NOT_READY", "The task is already running; " + dep.getNumber() + " is not approved yet");
            }
        }
    }

    private WorkflowTask dependency(UUID companyId, UUID dependsOnId, UUID self) {
        WorkflowTask dep = tasks.findByIdAndCompanyId(dependsOnId, companyId)
                .orElseThrow(() -> ErpException.badRequest("DEP_NOT_FOUND", "Unknown dependency"));
        if (dep.getStatus() == TaskStatus.CANCELLED) throw ErpException.badRequest("DEP_NOT_FOUND", "The task it depends on was cancelled");
        Set<UUID> seen = new HashSet<>();
        for (WorkflowTask d = dep; d != null && seen.add(d.getId());
                d = d.getDependsOnId() == null ? null : tasks.findByIdAndCompanyId(d.getDependsOnId(), companyId).orElse(null)) {
            if (d.getId().equals(self)) throw ErpException.unprocessable("DEPENDENCY_CYCLE", "The tasks would wait for each other");
        }
        return dep;
    }

    private static void apply(WorkflowTask t, TaskCommand c) {
        t.edit(c.name(), c.sopRef(), c.taskType(), c.priority() == null ? "P2" : c.priority(), c.assigneeId(), c.reviewerId(), c.approverId(),
                c.startDate(), c.deadline(), c.dependsOnId(), c.notes());
    }

    private static boolean waitsForC2(WorkflowTask t, WorkflowProduct p) {
        return t.getDepartment().needsC2() && (p == null || !p.c2Complete());
    }

    private void requireRunnable(WorkflowTask t) {
        requireC2(t);
        requireDependencyReady(t);
        if ("ADS_LAUNCH".equals(t.getTaskType())) requireGoLive(t, true);
    }

    private void requireC2(WorkflowTask t) {
        if (waitsForC2(t, product(t))) throw ErpException.unprocessable("C2_NOT_COMPLETE", "The product's C2 hand-off is not complete");
    }

    private void requireDependencyReady(WorkflowTask t) {
        if (t.getDependsOnId() == null) return;
        WorkflowTask dep = tasks.findByIdAndCompanyId(t.getDependsOnId(), t.getCompanyId()).orElseThrow();
        if (!dep.getStatus().ready()) throw ErpException.unprocessable("DEP_NOT_READY", dep.getNumber() + " is not approved yet");
    }

    private void requireGoLive(WorkflowTask t, boolean ads) {
        WorkflowProduct p = product(t);
        if (p == null || !(ads ? p.isAdsEligible() : p.isWebEligible())) {
            throw ErpException.unprocessable(ads ? "ADS_NOT_ELIGIBLE" : "PUBLISH_NOT_ELIGIBLE", "The Go-Live check (C3) does not allow this yet");
        }
    }

    private WorkflowProduct product(WorkflowTask t) {
        return t.getProductId() == null ? null : products.findByIdAndCompanyId(t.getProductId(), t.getCompanyId()).orElse(null);
    }

    /** Unblocks; if the product's C2 is (still) open the task keeps waiting for that instead. */
    private void release(WorkflowTask t) {
        t.unblock();
        if (waitsForC2(t, product(t))) t.block(BlockedKind.C2, WAITING_C2);
    }

    private void releaseDependents(WorkflowTask done) {
        for (WorkflowTask d : tasks.findByCompanyIdAndDependsOnIdOrderByNumberAsc(done.getCompanyId(), done.getId())) {
            if (d.getBlockedKind() != BlockedKind.TASK) {
                // not blocked by hand, it simply could not start before
                if (d.getStatus() == TaskStatus.TODO) notify.task("TASK_UNBLOCKED", d, List.of(d.getAssigneeId()), null);
                continue;
            }
            release(d);
            if (d.getStatus() != TaskStatus.BLOCKED) notify.task("TASK_UNBLOCKED", d, List.of(d.getAssigneeId()), null);
            tasks.save(d);
            record("unblocked", d, "Released " + d.getNumber() + ": " + done.getNumber() + " approved", Map.of());
        }
        tasks.flush();
    }

    private static void notPerformer(WorkflowTask t, String code, String message) {
        if (t.getAssigneeId().equals(CurrentUser.id())) throw ErpException.forbidden(code, message);
    }

    private static void require(WorkflowTask t, TaskStatus expected) {
        if (t.getStatus() != expected) {
            throw ErpException.unprocessable("INVALID_STATUS", "Not possible while the task is " + t.getStatus().name().toLowerCase());
        }
    }

    private Counts count(WorkflowTask t, CheckCommand c) {
        List<Issue> open = issues.blocking(t.getId());
        List<String> unchecked = open.stream().filter(i -> i.getStatus() == IssueStatus.READY_FOR_RECHECK).map(Issue::getNumber).toList();
        if (!unchecked.isEmpty()) throw ErpException.unprocessable("RECHECK_FIRST", "Recheck the repaired issues first: " + String.join(", ", unchecked));
        List<NewIssue> found = found(c);
        for (NewIssue n : found) {
            if (n.errorCode() == null || n.severity() == null) throw ErpException.badRequest("MISSING_REQUIRED", "Error code and severity are required");
            requireText(n.description(), "FAIL_NEEDS_COMMENT", "Describe the error so it can be fixed");
        }
        return new Counts(of(open, found, Severity.CRITICAL), of(open, found, Severity.MAJOR), c.minor() + of(List.of(), found, Severity.MINOR),
                Stream.concat(found.stream().map(NewIssue::description), open.stream().map(i -> i.getNumber() + ": " + i.getDescription())).toList());
    }

    private static int of(List<Issue> open, List<NewIssue> found, Severity s) {
        return (int) (open.stream().filter(i -> i.getSeverity() == s).count() + found.stream().filter(n -> n.severity() == s).count());
    }

    private static List<NewIssue> found(CheckCommand c) {
        return c.issues() == null ? List.of() : c.issues();
    }

    /** Why something was sent back: the comment, else the errors. */
    private static String explain(CheckCommand c, Counts n) {
        if (c.comments() != null && !c.comments().isBlank()) return c.comments();
        return n == null ? String.join("; ", found(c).stream().map(NewIssue::description).toList()) : String.join("; ", n.texts());
    }

    private static void requireText(String s, String code, String message) {
        if (s == null || s.isBlank()) throw ErpException.badRequest(code, message);
    }

    // ---------------------------------------------------------------- plumbing

    private WorkflowTask lock(UUID id) {
        return tasks.lock(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("task"));
    }

    private WorkflowTask own(UUID id) {
        access.require("workflow:update");
        WorkflowTask t = lock(id);
        team.requireMember(t.getCompanyId());
        if (!t.getAssigneeId().equals(CurrentUser.id())) throw ErpException.forbidden("NOT_ASSIGNEE", "Only the assignee can do this");
        return t;
    }

    private UUID log(WorkflowTask t, QcLevel level, Counts n, CheckCommand c) {
        String comments = c.comments() == null || c.comments().isBlank() ? String.join("\n", n.texts()) : c.comments();
        if (comments.length() > 2000) comments = comments.substring(0, 2000);
        return logs.saveAndFlush(new QcLog(numbers.nextDaily(t.getCompanyId(), "QCL", team.today(t.getCompanyId())), t, level,
                logs.countByTaskIdAndLevel(t.getId(), level) + 1, CurrentUser.id(), n.critical(), n.major(), n.minor(), c.decision(),
                c.checklist(), comments, c.evidence(), clock.instant())).getId();
    }

    private TaskDetail saved(String action, WorkflowTask t, String summary, Map<String, Object> details) {
        tasks.saveAndFlush(t);
        record(action, t, summary, details);
        return detail(t);
    }

    /** Every action on a task ends here: the audit log, and the history the KPI and SLA are measured from. */
    private void record(String action, WorkflowTask t, String summary, Map<String, Object> details) {
        events.save(new TaskEvent(t, clock.instant()));
        audit.record("workflow_task." + action, "workflow_task", t.getId(), summary, details);
    }

    private TaskDetail detail(WorkflowTask t) {
        UUID companyId = t.getCompanyId();
        return new TaskDetail(views(companyId, List.of(t)).getFirst(), logViews(companyId, logs.findByTaskIdOrderByCreatedAtAsc(t.getId())),
                views(companyId, tasks.findByCompanyIdAndDependsOnIdOrderByNumberAsc(companyId, t.getId())));
    }

    private List<QcLogView> logViews(UUID companyId, List<QcLog> list) {
        if (list.isEmpty()) return List.of();
        Map<UUID, String> names = team.names(companyId, list.stream().flatMap(l -> Stream.of(l.getPerformerId(), l.getReviewerId())).distinct().toList());
        Map<UUID, WorkflowTask> ts = taskIndex(companyId, list.stream().map(QcLog::getTaskId));
        return list.stream().map(l -> new QcLogView(l.getId(), l.getNumber(), l.getTaskId(), ts.get(l.getTaskId()).getNumber(),
                ts.get(l.getTaskId()).getName(), l.getLevel().name(), l.getAttempt(), l.getVersionRef(), names.get(l.getPerformerId()),
                names.get(l.getReviewerId()), l.getChecklist(), l.getCritical(), l.getMajor(), l.getMinor(), l.getResult().name(),
                l.getDecision() == null ? null : l.getDecision().name(), l.getComments(), l.getEvidence(), l.getCreatedAt())).toList();
    }

    private Map<UUID, WorkflowTask> taskIndex(UUID companyId, Stream<UUID> ids) {
        Set<UUID> s = ids.filter(x -> x != null).collect(Collectors.toSet());
        return s.isEmpty() ? Map.of() : tasks.findByCompanyIdAndIdIn(companyId, s).stream().collect(Collectors.toMap(WorkflowTask::getId, t -> t));
    }

    private Map<UUID, WorkflowProduct> productIndex(UUID companyId, Collection<WorkflowTask> list) {
        Set<UUID> s = list.stream().map(WorkflowTask::getProductId).filter(x -> x != null).collect(Collectors.toSet());
        return s.isEmpty() ? Map.of()
                : products.findByCompanyIdAndIdIn(companyId, s).stream().collect(Collectors.toMap(WorkflowProduct::getId, p -> p));
    }
}
