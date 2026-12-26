package com.company.erp.modules.workflow.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.workflow.application.WorkflowProductService.ProductRow;
import com.company.erp.modules.workflow.domain.BlockedKind;
import com.company.erp.modules.workflow.domain.Department;
import com.company.erp.modules.workflow.domain.Handoff;
import com.company.erp.modules.workflow.domain.HandoffCode;
import com.company.erp.modules.workflow.domain.HandoffStatus;
import com.company.erp.modules.workflow.domain.Issue;
import com.company.erp.modules.workflow.domain.Severity;
import com.company.erp.modules.workflow.domain.TaskStatus;
import com.company.erp.modules.workflow.domain.TeamMember;
import com.company.erp.modules.workflow.domain.WorkflowProduct;
import com.company.erp.modules.workflow.domain.WorkflowTask;
import com.company.erp.modules.workflow.repository.HandoffRepository;
import com.company.erp.modules.workflow.repository.IssueRepository;
import com.company.erp.modules.workflow.repository.WorkflowProductRepository;
import com.company.erp.modules.workflow.repository.WorkflowTaskRepository;
import com.company.erp.shared.security.AccessControl;

/** The operations manager's page: what is stuck between departments, who has to act, and how the work is spread (F26 tab 00). */
@Service
public class CoordinationService {

    private static final int DONE_DAYS = 90;

    public record Totals(int open, int overdue, int dueSoon, int blocked, int waitingCheck, int handoffsWaiting, int handoffsOverdue, int openIssues,
            int criticalIssues, int done, Integer onTimePercent, Double averageRevisions) {
    }

    /**
     * Something that cannot go on until somebody acts. {@code waiting}: the department held up; {@code on}: the department that has
     * to act (null: somebody outside the company). {@code person} is who exactly.
     */
    public record Wait(String kind, Department waiting, Department on, String person, UUID taskId, String number, String name, String productCode,
            String detail, LocalDate due, boolean overdue) {
    }

    public record DepartmentRow(Department department, Map<TaskStatus, Long> tasks, int overdue, int toReceive, int openIssues) {
    }

    public record PersonRow(UUID userId, String name, String roleCode, Department department, int open, int overdue, int blocked, int toCheck,
            int toReceive, int issues, int done) {
    }

    public record Overview(LocalDate today, Totals totals, List<Wait> waits, List<DepartmentRow> departments, List<ProductRow> products,
            List<PersonRow> people) {
    }

    private final WorkflowTaskRepository tasks;
    private final WorkflowProductRepository products;
    private final HandoffRepository handoffs;
    private final IssueRepository issues;
    private final WorkflowProductService productService;
    private final TeamService team;
    private final AccessControl access;

    public CoordinationService(WorkflowTaskRepository tasks, WorkflowProductRepository products, HandoffRepository handoffs, IssueRepository issues,
            WorkflowProductService productService, TeamService team, AccessControl access) {
        this.tasks = tasks;
        this.products = products;
        this.handoffs = handoffs;
        this.issues = issues;
        this.productService = productService;
        this.team = team;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public Overview overview() {
        access.require("workflow:read");
        UUID companyId = access.requireCompanyId();
        LocalDate today = team.today(companyId);
        List<WorkflowTask> open = tasks.findByCompanyIdAndStatusIn(companyId, EnumSet.complementOf(EnumSet.of(TaskStatus.DONE, TaskStatus.CANCELLED)));
        List<WorkflowTask> done = tasks.findByCompanyIdAndStatusAndCompletedOnGreaterThanEqual(companyId, TaskStatus.DONE, today.minusDays(DONE_DAYS));
        List<Handoff> sent = handoffs.findByCompanyIdAndStatus(companyId, HandoffStatus.SENT);
        List<Issue> trouble = issues.search(companyId, IssueService.OPEN, null, null, PageRequest.of(0, 1000));
        List<WorkflowProduct> ps = products.findByCompanyIdOrderByCodeAsc(companyId);
        Map<UUID, TeamMember> members = team.index(companyId);

        Predicate<WorkflowTask> late = t -> t.getDeadline().isBefore(today);
        long onTime = done.stream().filter(t -> !t.getCompletedOn().isAfter(t.getDeadline())).count();
        Totals totals = new Totals(open.size(), count(open, late), count(open, t -> !late.test(t) && !t.getDeadline().isAfter(today.plusDays(1))),
                count(open, t -> t.getStatus() == TaskStatus.BLOCKED), count(open, t -> t.getStatus() == TaskStatus.QC_PENDING), sent.size(),
                count(sent, h -> h.getDueDate().isBefore(today)), trouble.size(), count(trouble, i -> i.getSeverity() == Severity.CRITICAL), done.size(),
                done.isEmpty() ? null : (int) Math.round(100.0 * onTime / done.size()),
                done.isEmpty() ? null : Math.round(10.0 * done.stream().mapToInt(WorkflowTask::getRevisionCount).sum() / done.size()) / 10.0);

        Map<UUID, Department> taskDepartment = tasks.findByCompanyIdAndIdIn(companyId, Stream.concat(trouble.stream().map(Issue::getTaskId),
                sent.stream().map(Handoff::getTaskId)).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(WorkflowTask::getId, WorkflowTask::getDepartment));
        List<DepartmentRow> departments = Stream.of(Department.values()).map(d -> {
            List<WorkflowTask> mine = open.stream().filter(t -> t.getDepartment() == d).toList();
            Map<TaskStatus, Long> by = mine.stream().collect(Collectors.groupingBy(WorkflowTask::getStatus, Collectors.counting()));
            return new DepartmentRow(d, by, count(mine, late), count(sent, h -> h.getToDepartment() == d), count(trouble, i -> taskDepartment.get(i.getTaskId()) == d));
        }).toList();

        Map<UUID, String> names = team.names(companyId, new ArrayList<>(members.keySet()));
        List<PersonRow> people = members.values().stream().filter(TeamMember::isActive).map(m -> {
            UUID id = m.getUserId();
            List<WorkflowTask> mine = open.stream().filter(t -> t.getAssigneeId().equals(id)).toList();
            return new PersonRow(id, names.get(id), m.getRoleCode().name(), m.getDepartment(), mine.size(), count(mine, late),
                    count(mine, t -> t.getStatus() == TaskStatus.BLOCKED),
                    count(open, t -> t.getStatus() == TaskStatus.QC_PENDING && !"PASS".equals(t.getQcResult()) && t.getReviewerId().equals(id)),
                    count(sent, h -> h.getReceiverId().equals(id)), count(trouble, i -> i.getOwnerId().equals(id)),
                    count(done, t -> t.getAssigneeId().equals(id)));
        }).sorted(Comparator.comparing(PersonRow::open).reversed().thenComparing(PersonRow::name, Comparator.nullsLast(String::compareTo))).toList();

        return new Overview(today, totals, waits(companyId, today, open, sent, trouble, ps, members), departments, productService.rows(companyId, ps), people);
    }

    private List<Wait> waits(UUID companyId, LocalDate today, List<WorkflowTask> open, List<Handoff> sent, List<Issue> trouble, List<WorkflowProduct> ps,
            Map<UUID, TeamMember> members) {
        Map<UUID, WorkflowProduct> product = ps.stream().collect(Collectors.toMap(WorkflowProduct::getId, p -> p));
        Set<UUID> ids = Stream.of(open.stream().map(WorkflowTask::getDependsOnId), sent.stream().map(Handoff::getTaskId), trouble.stream().map(Issue::getTaskId))
                .flatMap(s -> s).filter(x -> x != null).collect(Collectors.toSet());
        Map<UUID, WorkflowTask> task = tasks.findByCompanyIdAndIdIn(companyId, ids).stream().collect(Collectors.toMap(WorkflowTask::getId, t -> t));
        open.forEach(t -> task.put(t.getId(), t));
        Set<UUID> approved = open.stream().filter(t -> t.getStatus() == TaskStatus.APPROVED).map(WorkflowTask::getId).collect(Collectors.toSet());
        Map<UUID, List<Handoff>> current = approved.isEmpty() ? Map.of()
                : WorkflowTaskService.latest(handoffs.findByTaskIdInOrderByAttemptAsc(approved)).stream().collect(Collectors.groupingBy(Handoff::getTaskId));
        Map<UUID, String> names = team.names(companyId, Stream.of(members.keySet().stream(), task.values().stream().map(WorkflowTask::getAssigneeId),
                task.values().stream().map(WorkflowTask::getReviewerId), sent.stream().map(Handoff::getReceiverId), trouble.stream().map(Issue::getOwnerId),
                ps.stream().map(WorkflowProduct::getOwnerUserId)).flatMap(s -> s).toList());

        List<Wait> out = new ArrayList<>();
        for (WorkflowTask t : open) {
            WorkflowProduct p = product.get(t.getProductId());
            WorkflowTask dep = task.get(t.getDependsOnId());
            boolean late = t.getDeadline().isBefore(today);
            if (t.getBlockedKind() == BlockedKind.C2) {
                out.add(wait("C2", t.getDepartment(), Department.RND, p == null ? null : names.get(p.getOwnerUserId()), t, p, null, t.getDeadline(), late));
            } else if (t.getBlockedKind() == BlockedKind.EXTERNAL) {
                out.add(wait("EXTERNAL", t.getDepartment(), null, null, t, p, t.getBlockedReason(), t.getDeadline(), late));
            } else if ((t.getStatus() == TaskStatus.TODO || t.getBlockedKind() == BlockedKind.TASK) && dep != null && !dep.getStatus().ready()) {
                out.add(wait("TASK", t.getDepartment(), dep.getDepartment(), names.get(dep.getAssigneeId()), t, p, dep.getNumber() + " · " + dep.getName(),
                        dep.getDeadline(), dep.getDeadline().isBefore(today)));
            } else if (t.getStatus() == TaskStatus.QC_PENDING) {
                boolean passed = "PASS".equals(t.getQcResult());
                UUID who = passed ? t.getApproverId() : t.getReviewerId();
                TeamMember m = who == null ? null : members.get(who);
                out.add(wait(passed ? "APPROVAL" : "QC", t.getDepartment(), m == null ? Department.SYS : m.getDepartment(), who == null ? null : names.get(who), t, p,
                        null, t.getDeadline(), late));
            } else if (t.getStatus() == TaskStatus.APPROVED) {
                List<Handoff> last = current.getOrDefault(t.getId(), List.of());
                if (last.isEmpty() && HandoffCode.existsFrom(t.getDepartment())) {
                    out.add(wait("NOT_SENT", null, t.getDepartment(), names.get(t.getAssigneeId()), t, p, null, t.getDeadline(), late));
                }
                for (Handoff h : last) {
                    if (h.needsResend()) {
                        out.add(wait("NOT_SENT", h.getToDepartment(), t.getDepartment(), names.get(t.getAssigneeId()), t, p, h.getCode().name(), t.getDeadline(), late));
                    }
                }
            }
        }
        for (Handoff h : sent) {
            WorkflowTask t = task.get(h.getTaskId());
            out.add(wait("RECEIPT", h.getFromDepartment(), h.getToDepartment(), names.get(h.getReceiverId()), t, product.get(t.getProductId()),
                    h.getCode().name(), h.getDueDate(), h.getDueDate().isBefore(today)));
        }
        for (Issue i : trouble) {
            if (!i.getSeverity().blocking()) continue;
            WorkflowTask t = task.get(i.getTaskId());
            TeamMember owner = members.get(i.getOwnerId());
            TeamMember finder = members.get(i.getDetectedBy());
            out.add(wait("ISSUE", finder == null ? null : finder.getDepartment(), owner == null ? t.getDepartment() : owner.getDepartment(),
                    names.get(i.getOwnerId()), t, product.get(t.getProductId()), i.getNumber() + " · " + i.getDescription(), i.getDueDate(),
                    i.getDueDate().isBefore(today)));
        }
        out.sort(Comparator.comparing(Wait::overdue).reversed().thenComparing(Wait::due).thenComparing(Wait::number));
        return out;
    }

    private static Wait wait(String kind, Department waiting, Department on, String person, WorkflowTask t, WorkflowProduct p, String detail, LocalDate due,
            boolean overdue) {
        return new Wait(kind, waiting, on, person, t.getId(), t.getNumber(), t.getName(), p == null ? null : p.getCode(), detail, due, overdue);
    }

    private static <T> int count(List<T> list, Predicate<T> test) {
        return (int) list.stream().filter(test).count();
    }
}
