package com.company.erp.modules.workflow.application;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import com.company.erp.modules.workflow.domain.Escalation;
import com.company.erp.modules.workflow.domain.Handoff;
import com.company.erp.modules.workflow.domain.Issue;
import com.company.erp.modules.workflow.domain.RoleCode;
import com.company.erp.modules.workflow.domain.TeamMember;
import com.company.erp.modules.workflow.domain.WorkflowProduct;
import com.company.erp.modules.workflow.domain.WorkflowTask;
import com.company.erp.modules.workflow.repository.WorkflowProductRepository;
import com.company.erp.shared.notifications.NotificationEvent;
import com.company.erp.shared.security.CurrentUser;

/**
 * Tells the people who have to act next, or whose work was affected. Never the person who did it, and only active team members.
 * The kinds have their texts in the client.
 */
@Component
class WorkflowNotifier {

    private static final int DETAIL = 300;

    private final ApplicationEventPublisher events;
    private final TeamService team;
    private final WorkflowProductRepository products;

    WorkflowNotifier(ApplicationEventPublisher events, TeamService team, WorkflowProductRepository products) {
        this.events = events;
        this.team = team;
        this.products = products;
    }

    void task(String kind, WorkflowTask t, Collection<UUID> to, String detail) {
        Map<String, String> p = params(t, detail);
        p.put("number", t.getNumber());
        send(kind, t.getCompanyId(), to, "workflow_task", t.getId(), p);
    }

    void handoff(String kind, Handoff h, WorkflowTask t, Collection<UUID> to, String detail) {
        Map<String, String> p = params(t, detail);
        p.put("number", h.getNumber());
        p.put("from", h.getFromDepartment().name());
        p.put("to", h.getToDepartment().name());
        p.put("version", h.getVersionRef());
        send(kind, h.getCompanyId(), to, "workflow_task", t.getId(), p);
    }

    void issue(String kind, Issue i, WorkflowTask t, Collection<UUID> to, String detail) {
        Map<String, String> p = params(t, detail);
        p.put("number", i.getNumber());
        send(kind, i.getCompanyId(), to, "workflow_task", t.getId(), p);
    }

    void product(String kind, WorkflowProduct w, Collection<UUID> to, String detail) {
        Map<String, String> p = new HashMap<>(Map.of("product", w.getCode(), "name", w.getName()));
        detail(p, detail);
        send(kind, w.getCompanyId(), to, "workflow_product", w.getId(), p);
    }

    /** One notice for all tasks somebody got from a spreadsheet. */
    void imported(UUID companyId, UUID to, int count) {
        send("TASKS_IMPORTED", companyId, Set.of(to), null, null, new HashMap<>(Map.of("count", String.valueOf(count))));
    }

    /** A digest without an actor; at most one per person and key. */
    void reminder(String kind, UUID companyId, UUID to, Map<String, String> params, String key) {
        events.publishEvent(new NotificationEvent(companyId, Set.of(to), kind, null, null, params, key));
    }

    // ---------------------------------------------------------------- who

    Set<UUID> approvers(UUID companyId) {
        return members(companyId, TeamMember::mayApprove);
    }

    /** The approver of a task: the named one, or everybody who may approve somebody else's work. */
    Set<UUID> approvers(WorkflowTask t) {
        if (t.getApproverId() != null) return Set.of(t.getApproverId());
        return members(t.getCompanyId(), m -> m.mayApprove() && !m.getUserId().equals(t.getAssigneeId()));
    }

    Set<UUID> coordinators(UUID companyId) {
        return members(companyId, m -> m.getRoleCode() == RoleCode.QL);
    }

    Set<UUID> leaders(UUID companyId, Escalation level) {
        return level == Escalation.DIRECTOR ? members(companyId, m -> m.getRoleCode() == RoleCode.GD) : coordinators(companyId);
    }

    Set<UUID> members(UUID companyId, Predicate<TeamMember> which) {
        return team.index(companyId).values().stream().filter(which).map(TeamMember::getUserId)
                .collect(Collectors.toCollection(HashSet::new));
    }

    // ----------------------------------------------------------------

    private void send(String kind, UUID companyId, Collection<UUID> to, String subjectType, UUID subjectId, Map<String, String> params) {
        UUID me = CurrentUser.id();
        Map<UUID, TeamMember> members = team.index(companyId);
        Set<UUID> people = new HashSet<>(to);
        people.removeIf(id -> id == null || id.equals(me) || !members.containsKey(id) || !members.get(id).isActive());
        if (people.isEmpty()) return;
        String actor = team.names(companyId, List.of(me)).get(me);
        if (actor != null) params.put("actor", actor);
        events.publishEvent(new NotificationEvent(companyId, people, kind, subjectType, subjectId, params, null));
    }

    private Map<String, String> params(WorkflowTask t, String detail) {
        Map<String, String> p = new HashMap<>(Map.of("name", t.getName(), "date", t.getDeadline().toString()));
        if (t.getProductId() != null) {
            products.findByIdAndCompanyId(t.getProductId(), t.getCompanyId()).ifPresent(w -> p.put("product", w.getCode()));
        }
        detail(p, detail);
        return p;
    }

    private static void detail(Map<String, String> p, String detail) {
        if (detail == null || detail.isBlank()) return;
        String s = detail.trim();
        p.put("detail", s.length() > DETAIL ? s.substring(0, DETAIL - 1) + "…" : s);
    }
}
