package com.company.erp.modules.workflow.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.workflow.application.WorkflowTaskService.TaskCommand;
import com.company.erp.modules.workflow.domain.Change;
import com.company.erp.modules.workflow.domain.ChangeImpact;
import com.company.erp.modules.workflow.domain.ChangeKind;
import com.company.erp.modules.workflow.domain.ChangeParty;
import com.company.erp.modules.workflow.domain.ChangeStatus;
import com.company.erp.modules.workflow.domain.Department;
import com.company.erp.modules.workflow.domain.Escalation;
import com.company.erp.modules.workflow.domain.Handoff;
import com.company.erp.modules.workflow.domain.HandoffStatus;
import com.company.erp.modules.workflow.domain.TaskStatus;
import com.company.erp.modules.workflow.domain.TeamMember;
import com.company.erp.modules.workflow.domain.WorkflowProduct;
import com.company.erp.modules.workflow.domain.WorkflowTask;
import com.company.erp.modules.workflow.repository.ChangePartyRepository;
import com.company.erp.modules.workflow.repository.ChangeRepository;
import com.company.erp.modules.workflow.repository.HandoffRepository;
import com.company.erp.modules.workflow.repository.WorkflowProductRepository;
import com.company.erp.modules.workflow.repository.WorkflowTaskRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.persistence.DocumentNumbers;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

/**
 * Changes after a hand-off (SYS-05 step 9). The owner of the data says what changes and what it means for every department that
 * uses it, none left out; somebody else approves; then each affected department gets a REPAIR task that runs through QC and
 * approval like any other.
 */
@Service
public class ChangeService {

    private static final String SOP = "SYS-05";

    public record PartyCommand(Department department, ChangeImpact impact, String note, UUID assigneeId, LocalDate deadline) {
    }

    /** A department using the product's data: {@code people} received a hand-off or have a task; {@code uses} says which. */
    public record User(Department department, List<UUID> people, List<String> uses) {
    }

    public record PartyView(Department department, ChangeImpact impact, String note, String assigneeName, LocalDate deadline, UUID taskId, String taskNumber,
            TaskStatus taskStatus) {
    }

    /** {@code pending}: departments that still have to update their work. */
    public record ChangeView(UUID id, String number, UUID productId, String productCode, String productName, Department sourceDepartment, ChangeKind kind,
            String description, String oldValue, String newValue, LocalDate effectiveDate, String versionRef, String link, boolean critical, ChangeStatus status,
            String authorName, Instant createdAt, String decidedByName, Instant decidedAt, String decisionNote, List<PartyView> parties, int pending,
            List<String> actions) {
    }

    private final ChangeRepository changes;
    private final ChangePartyRepository parties;
    private final WorkflowProductRepository products;
    private final WorkflowTaskRepository tasks;
    private final HandoffRepository handoffs;
    private final WorkflowTaskService taskService;
    private final WorkflowNotifier notify;
    private final TeamService team;
    private final DocumentNumbers numbers;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;

    public ChangeService(ChangeRepository changes, ChangePartyRepository parties, WorkflowProductRepository products, WorkflowTaskRepository tasks,
            HandoffRepository handoffs, WorkflowTaskService taskService, WorkflowNotifier notify, TeamService team, DocumentNumbers numbers,
            AccessControl access, AuditPublisher audit, Clock clock) {
        this.changes = changes;
        this.parties = parties;
        this.products = products;
        this.tasks = tasks;
        this.handoffs = handoffs;
        this.taskService = taskService;
        this.notify = notify;
        this.team = team;
        this.numbers = numbers;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ChangeView> list(UUID productId) {
        access.require("workflow:read");
        UUID companyId = access.requireCompanyId();
        return views(companyId, changes.search(companyId, productId, PageRequest.of(0, 200)));
    }

    /** Who uses the product's data now, apart from the department that owns it. */
    @Transactional(readOnly = true)
    public List<User> users(UUID productId, Department source) {
        access.require("workflow:read");
        UUID companyId = access.requireCompanyId();
        products.findByIdAndCompanyId(productId, companyId).orElseThrow(() -> ErpException.notFound("product"));
        return List.copyOf(using(companyId, productId, source).values());
    }

    @Transactional
    public ChangeView propose(UUID productId, Department source, Change.Content c, List<PartyCommand> lines) {
        access.require("workflow:update");
        UUID companyId = access.requireCompanyId();
        WorkflowProduct p = products.lock(productId, companyId).orElseThrow(() -> ErpException.notFound("product"));
        if (team.requireMember(companyId).getDepartment() != source) access.require("workflow:manage");
        if (c.oldValue().trim().equals(c.newValue().trim())) throw ErpException.badRequest("CHANGE_NOTHING", "The old and the new value are the same");
        Map<Department, User> using = using(companyId, productId, source);
        if (using.isEmpty()) throw ErpException.unprocessable("CHANGE_NOT_NEEDED", "No other department uses this data yet; just hand over the right version");
        Set<Department> seen = new HashSet<>();
        Map<UUID, TeamMember> members = team.index(companyId);
        LocalDate today = team.today(companyId);
        for (PartyCommand l : lines) {
            if (l.department() == source || !seen.add(l.department())) throw ErpException.badRequest("CHANGE_PARTY_INVALID", "One line per other department");
            if (l.impact() == ChangeImpact.NO) continue;
            TeamMember m = members.get(l.assigneeId());
            if (m == null || !m.isActive() || m.getDepartment() != l.department()) {
                throw ErpException.badRequest("RECEIVER_NOT_IN_DEPARTMENT", "Choose somebody of " + l.department());
            }
            if (l.deadline() == null || l.deadline().isBefore(today)) throw ErpException.badRequest("DUE_BEFORE_DETECTED", "The deadline is missing or in the past");
        }
        List<String> left = using.keySet().stream().filter(d -> !seen.contains(d)).map(Enum::name).toList();
        if (!left.isEmpty()) throw ErpException.badRequest("CHANGE_PARTIES_MISSING", "Assess every department using the data: " + String.join(", ", left));
        if (lines.stream().allMatch(l -> l.impact() == ChangeImpact.NO)) {
            throw ErpException.badRequest("CHANGE_NO_IMPACT", "A change that affects nobody needs no notice");
        }
        Change change = changes.saveAndFlush(new Change(numbers.nextDaily(companyId, "CHG", today), p, source, c, CurrentUser.id()));
        parties.saveAllAndFlush(lines.stream().map(l -> new ChangeParty(change.getId(), l.department(), l.impact(), l.note(), l.assigneeId(), l.deadline())).toList());
        record("proposed", change, "Proposed " + change.getNumber() + " for " + p.getCode(), Map.of("kind", c.kind().name(), "critical", change.isCritical()));
        notify.product("CHANGE_PROPOSED", p, notify.approvers(companyId), summary(change));
        return view(change);
    }

    /** Creates the work and tells everybody who uses the data; a critical change also goes to the director. */
    @Transactional
    public ChangeView approve(UUID id) {
        Change c = decidable(id);
        UUID companyId = c.getCompanyId();
        WorkflowProduct p = products.lock(c.getProductId(), companyId).orElseThrow();
        c.decide(true, null, CurrentUser.id(), clock.instant());
        changes.saveAndFlush(c);
        LocalDate today = team.today(companyId);
        String what = summary(c);
        List<ChangeParty> lines = parties.findByChangeIdIn(Set.of(id));
        Set<UUID> told = new HashSet<>();
        for (ChangeParty l : lines) {
            if (l.getImpact() == ChangeImpact.NO) continue;
            String name = "Cập nhật theo " + c.getNumber() + ": " + c.getDescription();
            String notes = "%s\nÁp dụng từ: %s · Phiên bản mới: %s%s\n%s: %s".formatted(what, c.getEffectiveDate(), c.getVersionRef(),
                    c.getLink() == null ? "" : " · " + c.getLink(), l.getImpact() == ChangeImpact.YES ? "Cần làm" : "Cần kiểm tra", l.getNote());
            WorkflowTask t = taskService.add(companyId, new TaskCommand(l.getDepartment(), p.getId(), name.length() > 300 ? name.substring(0, 299) + "…" : name, SOP,
                    "REPAIR", c.isCritical() ? "P1" : "P2", l.getAssigneeId(), reviewer(companyId, l), null, today,
                    l.getDeadline().isBefore(today) ? today : l.getDeadline(), null, notes, null), "CHANGE_TASK", what);
            l.assigned(t.getId());
            told.add(l.getAssigneeId());
        }
        parties.saveAllAndFlush(lines);
        record("approved", c, "Approved " + c.getNumber() + " for " + p.getCode(), Map.of("tasks", told.size()));
        if (c.isCritical()) {
            Set<UUID> directors = notify.leaders(companyId, Escalation.DIRECTOR);
            directors.removeAll(told);
            told.addAll(directors);
            notify.product("CHANGE_CRITICAL", p, directors, what);
        }
        Set<UUID> others = using(companyId, p.getId(), c.getSourceDepartment()).values().stream().flatMap(u -> u.people().stream()).collect(Collectors.toCollection(HashSet::new));
        others.add(c.getAuthorId());
        others.removeAll(told);
        notify.product("CHANGE_APPROVED", p, others, what);
        return view(c);
    }

    @Transactional
    public ChangeView reject(UUID id, String reason) {
        Change c = decidable(id);
        c.decide(false, reason, CurrentUser.id(), clock.instant());
        changes.saveAndFlush(c);
        record("rejected", c, "Rejected " + c.getNumber(), Map.of("reason", reason.trim()));
        notify.product("CHANGE_REJECTED", products.findByIdAndCompanyId(c.getProductId(), c.getCompanyId()).orElseThrow(), Set.of(c.getAuthorId()), reason);
        return view(c);
    }

    @Transactional
    public ChangeView withdraw(UUID id) {
        access.require("workflow:update");
        Change c = find(id);
        if (!c.getAuthorId().equals(CurrentUser.id())) access.require("workflow:manage");
        c.withdraw();
        changes.saveAndFlush(c);
        record("withdrawn", c, "Withdrew " + c.getNumber(), Map.of());
        return view(c);
    }

    // ----------------------------------------------------------------

    private Change decidable(UUID id) {
        access.require("workflow:update");
        Change c = find(id);
        team.requireApprover(c.getCompanyId());
        if (c.getAuthorId().equals(CurrentUser.id())) throw ErpException.forbidden("SELF_APPROVAL_FORBIDDEN", "Somebody else has to approve your change");
        return c;
    }

    private Change find(UUID id) {
        return changes.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("change"));
    }

    /** Departments with a current hand-off of the product or with work on it (done work included: it was made from the old data). */
    private Map<Department, User> using(UUID companyId, UUID productId, Department source) {
        Map<Department, User> out = new EnumMap<>(Department.class);
        List<WorkflowTask> list = tasks.findByCompanyIdAndProductIdOrderByNumberAsc(companyId, productId).stream()
                .filter(t -> t.getStatus() != TaskStatus.CANCELLED).toList();
        if (list.isEmpty()) return out;
        Map<UUID, WorkflowTask> byId = list.stream().collect(Collectors.toMap(WorkflowTask::getId, t -> t));
        for (Handoff h : WorkflowTaskService.latest(handoffs.findByTaskIdInOrderByAttemptAsc(byId.keySet()))) {
            if (h.getStatus() != HandoffStatus.SENT && h.getStatus() != HandoffStatus.ACCEPTED) continue;
            use(out, source, h.getToDepartment(), h.getReceiverId(), h.getCode() + " · " + byId.get(h.getTaskId()).getName() + " · " + h.getVersionRef());
        }
        for (WorkflowTask t : list) use(out, source, t.getDepartment(), t.getAssigneeId(), t.getNumber() + " · " + t.getName());
        return out;
    }

    private static void use(Map<Department, User> out, Department source, Department d, UUID person, String what) {
        if (d == source || d == Department.SYS) return;
        User u = out.computeIfAbsent(d, x -> new User(x, new ArrayList<>(), new ArrayList<>()));
        if (!u.people().contains(person)) u.people().add(person);
        u.uses().add(what);
    }

    /** Whoever approves the change checks the update too; if that is not possible, a colleague of the department or anybody who may. */
    private UUID reviewer(UUID companyId, ChangeParty l) {
        UUID me = CurrentUser.id();
        return team.index(companyId).values().stream()
                .filter(m -> m.isActive() && !m.getUserId().equals(l.getAssigneeId()) && m.mayReview(SOP))
                .min(Comparator.comparing((TeamMember m) -> !m.getUserId().equals(me)).thenComparing(m -> m.getDepartment() != l.getDepartment())
                        .thenComparing(TeamMember::getUserId))
                .map(TeamMember::getUserId)
                .orElseThrow(() -> ErpException.unprocessable("REVIEWER_NOT_ALLOWED", "Nobody can check the work of " + l.getDepartment()));
    }

    private static String summary(Change c) {
        return c.getDescription() + ": " + c.getOldValue() + " → " + c.getNewValue();
    }

    private void record(String action, Change c, String summary, Map<String, Object> details) {
        audit.record("workflow_change." + action, "workflow_change", c.getId(), summary, details);
    }

    private ChangeView view(Change c) {
        return views(c.getCompanyId(), List.of(c)).getFirst();
    }

    private List<ChangeView> views(UUID companyId, Collection<Change> list) {
        if (list.isEmpty()) return List.of();
        Map<UUID, List<ChangeParty>> lines = parties.findByChangeIdIn(list.stream().map(Change::getId).toList()).stream()
                .collect(Collectors.groupingBy(ChangeParty::getChangeId));
        List<ChangeParty> all = lines.values().stream().flatMap(List::stream).toList();
        Map<UUID, WorkflowTask> ts = tasks.findByCompanyIdAndIdIn(companyId, all.stream().map(ChangeParty::getTaskId).filter(x -> x != null).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(WorkflowTask::getId, t -> t));
        Map<UUID, WorkflowProduct> ps = products.findByCompanyIdAndIdIn(companyId, list.stream().map(Change::getProductId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(WorkflowProduct::getId, p -> p));
        // the task may have been given to somebody else since
        Map<UUID, UUID> who = all.stream().filter(l -> l.getAssigneeId() != null)
                .collect(Collectors.toMap(ChangeParty::getId, l -> l.getTaskId() == null || !ts.containsKey(l.getTaskId()) ? l.getAssigneeId() : ts.get(l.getTaskId()).getAssigneeId()));
        Map<UUID, String> names = team.names(companyId, Stream.concat(who.values().stream(), list.stream().flatMap(c -> Stream.of(c.getAuthorId(), c.getDecidedBy())))
                .filter(x -> x != null).distinct().toList());
        UUID me = CurrentUser.id();
        TeamMember member = team.index(companyId).get(me);
        boolean work = access.has("workflow:update") && member != null && member.isActive();
        Set<TaskStatus> closed = EnumSet.of(TaskStatus.APPROVED, TaskStatus.DONE, TaskStatus.CANCELLED);
        return list.stream().map(c -> {
            WorkflowProduct p = ps.get(c.getProductId());
            List<PartyView> views = lines.getOrDefault(c.getId(), List.of()).stream().sorted(Comparator.comparing(ChangeParty::getDepartment)).map(l -> {
                WorkflowTask t = l.getTaskId() == null ? null : ts.get(l.getTaskId());
                return new PartyView(l.getDepartment(), l.getImpact(), l.getNote(), who.containsKey(l.getId()) ? names.get(who.get(l.getId())) : null,
                        t == null ? l.getDeadline() : t.getDeadline(), t == null ? null : t.getId(), t == null ? null : t.getNumber(), t == null ? null : t.getStatus());
            }).toList();
            List<String> actions = new ArrayList<>();
            if (c.getStatus() == ChangeStatus.PROPOSED) {
                boolean mine = c.getAuthorId().equals(me);
                if (work && !mine && member.mayApprove()) actions.addAll(List.of("APPROVE", "REJECT"));
                if (work && mine || access.has("workflow:manage")) actions.add("WITHDRAW");
            }
            return new ChangeView(c.getId(), c.getNumber(), p.getId(), p.getCode(), p.getName(), c.getSourceDepartment(), c.getKind(), c.getDescription(), c.getOldValue(),
                    c.getNewValue(), c.getEffectiveDate(), c.getVersionRef(), c.getLink(), c.isCritical(), c.getStatus(), names.get(c.getAuthorId()), c.getCreatedAt(),
                    c.getDecidedBy() == null ? null : names.get(c.getDecidedBy()), c.getDecidedAt(), c.getDecisionNote(), views,
                    (int) views.stream().filter(v -> v.taskStatus() != null && !closed.contains(v.taskStatus())).count(), actions);
        }).toList();
    }
}
