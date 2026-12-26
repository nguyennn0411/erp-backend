package com.company.erp.modules.workflow.application;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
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

import com.company.erp.modules.workflow.application.WorkflowTaskService.CheckCommand;
import com.company.erp.modules.workflow.domain.Decision;
import com.company.erp.modules.workflow.domain.Department;
import com.company.erp.modules.workflow.domain.Handoff;
import com.company.erp.modules.workflow.domain.HandoffCode;
import com.company.erp.modules.workflow.domain.HandoffStatus;
import com.company.erp.modules.workflow.domain.TaskStatus;
import com.company.erp.modules.workflow.domain.TeamMember;
import com.company.erp.modules.workflow.domain.WorkflowProduct;
import com.company.erp.modules.workflow.domain.WorkflowTask;
import com.company.erp.modules.workflow.repository.HandoffRepository;
import com.company.erp.modules.workflow.repository.WorkflowProductRepository;
import com.company.erp.modules.workflow.repository.WorkflowTaskRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.persistence.DocumentNumbers;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

/**
 * Hand-offs between departments (SYS-05): only approved outputs, along the H01–H12 matrix, to one named receiver per
 * department. The receiver goes through the seven checks and confirms, or returns it with the errors. The task is done when
 * every receiving department has confirmed the current version.
 */
@Service
public class HandoffService {

    static final int CHECKS = 7;

    public record SendCommand(HandoffCode code, Department toDepartment, UUID receiverId, String link, String quantity, String limitations,
            LocalDate dueDate, boolean packageComplete) {
    }

    /** {@code needsResend}: the latest attempt was returned or overtaken by a repair, and the task can be handed over again. */
    public record HandoffView(UUID id, String number, UUID taskId, String taskNumber, String taskName, String productCode, HandoffCode code,
            Department fromDepartment, Department toDepartment, UUID senderId, String senderName, UUID receiverId, String receiverName, int attempt,
            String versionRef, String link, String quantity, String limitations, LocalDate dueDate, boolean overdue, HandoffStatus status,
            String comments, Instant sentAt, Instant decidedAt, boolean needsResend, List<String> actions) {
    }

    private final HandoffRepository handoffs;
    private final WorkflowTaskRepository tasks;
    private final WorkflowProductRepository products;
    private final WorkflowTaskService taskService;
    private final WorkflowNotifier notify;
    private final TeamService team;
    private final DocumentNumbers numbers;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;

    public HandoffService(HandoffRepository handoffs, WorkflowTaskRepository tasks, WorkflowProductRepository products, WorkflowTaskService taskService,
            WorkflowNotifier notify, TeamService team, DocumentNumbers numbers, AccessControl access, AuditPublisher audit, Clock clock) {
        this.handoffs = handoffs;
        this.tasks = tasks;
        this.products = products;
        this.taskService = taskService;
        this.notify = notify;
        this.team = team;
        this.numbers = numbers;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    /** Waiting hand-offs, or (history) all of them; optionally only mine or those of a task. */
    @Transactional(readOnly = true)
    public List<HandoffView> list(boolean history, boolean mine, UUID taskId) {
        access.require("workflow:read");
        UUID companyId = access.requireCompanyId();
        Set<HandoffStatus> statuses = history || taskId != null ? EnumSet.allOf(HandoffStatus.class) : EnumSet.of(HandoffStatus.SENT);
        return views(companyId, handoffs.search(companyId, statuses, mine ? CurrentUser.id() : null, taskId, PageRequest.of(0, 300)));
    }

    @Transactional
    public HandoffView send(UUID taskId, SendCommand c) {
        access.require("workflow:update");
        UUID companyId = access.requireCompanyId();
        WorkflowTask t = tasks.lock(taskId, companyId).orElseThrow(() -> ErpException.notFound("task"));
        team.requireMember(companyId);
        if (!t.getAssigneeId().equals(CurrentUser.id())) access.require("workflow:manage");
        if (t.getStatus() != TaskStatus.APPROVED) throw ErpException.unprocessable("OUTPUT_NOT_APPROVED", "Only an approved output can be handed over");
        if (!c.code().connects(t.getDepartment(), c.toDepartment())) {
            throw ErpException.badRequest("HANDOFF_ROUTE", c.code() + " does not go from " + t.getDepartment() + " to " + c.toDepartment());
        }
        TeamMember receiver = team.index(companyId).get(c.receiverId());
        if (receiver == null || !receiver.isActive() || receiver.getDepartment() != c.toDepartment()) {
            throw ErpException.badRequest("RECEIVER_NOT_IN_DEPARTMENT", "The receiver does not work in that department");
        }
        if (c.receiverId().equals(t.getAssigneeId()) || c.receiverId().equals(CurrentUser.id())) {
            throw ErpException.badRequest("SELF_REVIEW", "Somebody else has to receive the output");
        }
        if (!c.packageComplete()) throw ErpException.unprocessable("HANDOFF_INCOMPLETE", "Check that every required part is in the package first");
        LocalDate today = team.today(companyId);
        LocalDate due = c.dueDate() == null ? nextWorkingDay(today) : c.dueDate();
        if (due.isBefore(today)) throw ErpException.badRequest("DUE_BEFORE_DETECTED", "The due date is in the past");
        List<Handoff> earlier = handoffs.findByTaskIdInOrderByAttemptAsc(Set.of(taskId)).stream()
                .filter(h -> h.getCode() == c.code() && h.getToDepartment() == c.toDepartment()).toList();
        if (!earlier.isEmpty()) {
            HandoffStatus last = earlier.getLast().getStatus();
            if (last == HandoffStatus.SENT || last == HandoffStatus.ACCEPTED) throw ErpException.conflict("ALREADY_HANDED_OVER", "This department already has the output");
        }
        Handoff h = handoffs.saveAndFlush(new Handoff(numbers.nextDaily(companyId, "HDO", today), t, c.code(), c.toDepartment(), CurrentUser.id(),
                c.receiverId(), earlier.isEmpty() ? 1 : earlier.getLast().getAttempt() + 1, c.link() == null || c.link().isBlank() ? t.getOutputLink() : c.link(),
                c.quantity(), c.limitations(), due, clock.instant()));
        record("sent", h, "Handed " + t.getNumber() + " " + h.getVersionRef() + " to " + h.getToDepartment(), Map.of("code", h.getCode().name()));
        notify.handoff("HANDOFF_SENT", h, t, List.of(h.getReceiverId()), h.getQuantity());
        return view(h);
    }

    /** Accepts (all seven checks done) or returns the hand-off; a return needs the errors, which become issues of the sender. */
    @Transactional
    public HandoffView decide(UUID id, boolean accept, Set<Integer> passedChecks, CheckCommand c) {
        access.require("workflow:update");
        UUID companyId = access.requireCompanyId();
        Handoff h = find(id, companyId);
        WorkflowTask t = tasks.lock(h.getTaskId(), companyId).orElseThrow();
        team.requireMember(companyId);
        if (!h.getReceiverId().equals(CurrentUser.id())) throw ErpException.forbidden("NOT_RECEIVER", "Only the named receiver can do this");
        if (h.getStatus() != HandoffStatus.SENT) throw ErpException.unprocessable("INVALID_STATUS", "The hand-off is no longer waiting for receipt");
        long checked = passedChecks == null ? 0 : passedChecks.stream().filter(n -> n != null && n >= 1 && n <= CHECKS).count();
        if (accept && checked < CHECKS) throw ErpException.unprocessable("CHECKS_INCOMPLETE", "Go through all seven checks before accepting");
        CheckCommand check = new CheckCommand(c.minor(), accept ? Decision.APPROVED : Decision.REVISION_REQUIRED,
                "SYS-05 %s: %d/%d".formatted(h.getCode(), checked, CHECKS), c.comments(), h.getLink(), c.issues());
        UUID log = taskService.receipt(t, check, h.getId());
        h.decide(accept, c.comments(), log, clock.instant());
        handoffs.saveAndFlush(h);
        record(accept ? "accepted" : "returned", h, (accept ? "Accepted " : "Returned ") + h.getNumber(), Map.of("code", h.getCode().name()));
        String errors = String.join("; ", c.issues() == null ? List.of() : c.issues().stream().map(IssueService.NewIssue::description).toList());
        notify.handoff(accept ? "HANDOFF_ACCEPTED" : "HANDOFF_RETURNED", h, t, List.of(h.getSenderId(), t.getAssigneeId()), accept ? c.comments() : errors);
        if (accept) taskService.closeIfHandedOver(t);
        else taskService.returnedByReceiver(t);
        return view(h);
    }

    /** The department no longer needs the output, or the wrong receiver was chosen. */
    @Transactional
    public HandoffView withdraw(UUID id) {
        access.require("workflow:update");
        UUID companyId = access.requireCompanyId();
        Handoff h = find(id, companyId);
        WorkflowTask t = tasks.lock(h.getTaskId(), companyId).orElseThrow();
        if (!h.getSenderId().equals(CurrentUser.id())) access.require("workflow:manage");
        boolean waiting = h.getStatus() == HandoffStatus.SENT;
        h.withdraw();
        handoffs.saveAndFlush(h);
        if (waiting) notify.handoff("HANDOFF_WITHDRAWN", h, t, List.of(h.getReceiverId()), null);
        record("withdrawn", h, "Withdrew " + h.getNumber(), Map.of());
        if (t.getStatus() == TaskStatus.APPROVED) taskService.closeIfHandedOver(t);
        return view(h);
    }

    // ----------------------------------------------------------------

    private static LocalDate nextWorkingDay(LocalDate d) {
        do d = d.plusDays(1); while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY);
        return d;
    }

    private Handoff find(UUID id, UUID companyId) {
        return handoffs.findByIdAndCompanyId(id, companyId).orElseThrow(() -> ErpException.notFound("handoff"));
    }

    private HandoffView view(Handoff h) {
        return views(h.getCompanyId(), List.of(h)).getFirst();
    }

    private void record(String action, Handoff h, String summary, Map<String, Object> details) {
        audit.record("workflow_handoff." + action, "workflow_handoff", h.getId(), summary, details);
    }

    private List<HandoffView> views(UUID companyId, Collection<Handoff> list) {
        if (list.isEmpty()) return List.of();
        Set<UUID> taskIds = list.stream().map(Handoff::getTaskId).collect(Collectors.toSet());
        Map<UUID, WorkflowTask> ts = tasks.findByCompanyIdAndIdIn(companyId, taskIds).stream().collect(Collectors.toMap(WorkflowTask::getId, t -> t));
        Set<UUID> productIds = ts.values().stream().map(WorkflowTask::getProductId).filter(x -> x != null).collect(Collectors.toSet());
        Map<UUID, String> codes = products.findByCompanyIdAndIdIn(companyId, productIds).stream()
                .collect(Collectors.toMap(WorkflowProduct::getId, WorkflowProduct::getCode));
        Set<UUID> latest = WorkflowTaskService.latest(handoffs.findByTaskIdInOrderByAttemptAsc(taskIds)).stream().map(Handoff::getId).collect(Collectors.toSet());
        Map<UUID, String> names = team.names(companyId, list.stream().flatMap(h -> Stream.of(h.getSenderId(), h.getReceiverId())).toList());
        UUID me = CurrentUser.id();
        boolean work = access.has("workflow:update");
        boolean manage = access.has("workflow:manage");
        LocalDate today = team.today(companyId);
        return list.stream().map(h -> {
            WorkflowTask t = ts.get(h.getTaskId());
            boolean waiting = h.getStatus() == HandoffStatus.SENT;
            boolean resend = latest.contains(h.getId()) && h.needsResend() && t.getStatus() == TaskStatus.APPROVED;
            List<String> actions = new ArrayList<>();
            if (work && waiting && h.getReceiverId().equals(me)) actions.addAll(List.of("ACCEPT", "RETURN"));
            boolean sender = work && (manage || h.getSenderId().equals(me));
            if (sender && resend) actions.add("RESEND");
            if (sender && (waiting || resend)) actions.add("WITHDRAW");
            return new HandoffView(h.getId(), h.getNumber(), t.getId(), t.getNumber(), t.getName(), codes.get(t.getProductId()), h.getCode(),
                    h.getFromDepartment(), h.getToDepartment(), h.getSenderId(), names.get(h.getSenderId()), h.getReceiverId(), names.get(h.getReceiverId()),
                    h.getAttempt(), h.getVersionRef(), h.getLink(), h.getQuantity(), h.getLimitations(), h.getDueDate(), waiting && h.getDueDate().isBefore(today),
                    h.getStatus(), h.getComments(), h.getSentAt(), h.getDecidedAt(), resend, actions);
        }).toList();
    }
}
