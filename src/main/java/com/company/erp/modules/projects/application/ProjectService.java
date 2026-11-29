package com.company.erp.modules.projects.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.access.MemberDirectory;
import com.company.erp.modules.organization.OrganizationDirectory;
import com.company.erp.modules.projects.ProjectDirectory.ProjectRole;
import com.company.erp.modules.projects.domain.Milestone;
import com.company.erp.modules.projects.domain.Project;
import com.company.erp.modules.projects.domain.ProjectMember;
import com.company.erp.modules.projects.repository.MilestoneRepository;
import com.company.erp.modules.projects.repository.ProjectMemberRepository;
import com.company.erp.modules.projects.repository.ProjectRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.ScopeType;
import com.company.erp.shared.security.ScopedResourceDeletedEvent;

@Service
public class ProjectService {

    private static final UUID NONE = new UUID(0, 0);

    public record ProjectView(UUID id, String code, String name, String description, String status, String priority,
            LocalDate startDate, LocalDate dueDate, UUID departmentId, String departmentName, UUID ownerUserId, String ownerName,
            int taskTotal, int taskDone, int progress, String myRole, long version, Instant createdAt, Instant updatedAt) {
    }

    public record ProjectCommand(String code, String name, String description, Project.Status status, Project.Priority priority,
            LocalDate startDate, LocalDate dueDate, UUID departmentId, UUID ownerUserId, Long version) {
    }

    public record MemberView(UUID userId, String fullName, String email, String role, boolean owner, boolean active) {
    }

    public record MilestoneView(UUID id, String name, String description, LocalDate dueDate, String status,
            Instant completedAt, long version) {
        static MilestoneView of(Milestone m) {
            return new MilestoneView(m.getId(), m.getName(), m.getDescription(), m.getDueDate(), m.getStatus().name(),
                    m.getCompletedAt(), m.getVersion() == null ? 0 : m.getVersion());
        }
    }

    private final ProjectRepository projects;
    private final ProjectMemberRepository projectMembers;
    private final MilestoneRepository milestones;
    private final ProjectAccessService projectAccess;
    private final MemberDirectory members;
    private final OrganizationDirectory organization;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public ProjectService(ProjectRepository projects, ProjectMemberRepository projectMembers, MilestoneRepository milestones,
            ProjectAccessService projectAccess, MemberDirectory members, OrganizationDirectory organization,
            AccessControl access, AuditPublisher audit, ApplicationEventPublisher events, Clock clock) {
        this.projects = projects;
        this.projectMembers = projectMembers;
        this.milestones = milestones;
        this.projectAccess = projectAccess;
        this.members = members;
        this.organization = organization;
        this.access = access;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<ProjectView> list(String q, Project.Status status, Pageable pageable) {
        UUID companyId = access.requireCompanyId();
        Set<UUID> visible = projectAccess.visibleProjectIds();
        boolean restrict = visible != null;
        var page = projects.search(companyId, q == null || q.isBlank() ? null : q.trim(), status, restrict,
                restrict && visible.isEmpty() ? Set.of(NONE) : restrict ? visible : Set.of(NONE), pageable);
        Map<UUID, String> owners = ownerNames(companyId, page.getContent());
        Map<UUID, String> departments = departmentNames(companyId);
        return PageResponse.of(page, p -> view(p, projectAccess.roleOf(p), owners, departments));
    }

    @Transactional(readOnly = true)
    public ProjectView get(UUID id) {
        projectAccess.require(id, ProjectRole.VIEWER);
        Project p = load(id);
        return view(p, projectAccess.roleOf(p), ownerNames(p.getCompanyId(), List.of(p)), departmentNames(p.getCompanyId()));
    }

    @Transactional
    public ProjectView create(ProjectCommand cmd) {
        access.require("project:create");
        UUID companyId = access.requireCompanyId();
        String code = cmd.code().trim().toUpperCase();
        if (projects.existsByCompanyIdAndCode(companyId, code)) {
            throw ErpException.conflict("PROJECT_CODE_TAKEN", "Project code already exists in this company");
        }
        UUID owner = cmd.ownerUserId() == null ? CurrentUser.id() : cmd.ownerUserId();
        Project p = new Project(companyId, code, owner);
        apply(p, cmd, owner);
        projects.saveAndFlush(p);
        projectMembers.save(new ProjectMember(companyId, p.getId(), owner, ProjectMember.Role.MANAGER, CurrentUser.id(), clock.instant()));
        if (!owner.equals(CurrentUser.id())) {
            projectMembers.save(new ProjectMember(companyId, p.getId(), CurrentUser.id(), ProjectMember.Role.MANAGER,
                    CurrentUser.id(), clock.instant()));
        }
        audit.record("project.created", "project", p.getId(), "Created project " + p.getName(), Map.of("code", p.getCode()));
        return view(p, ProjectRole.MANAGER, ownerNames(companyId, List.of(p)), departmentNames(companyId));
    }

    @Transactional
    public ProjectView update(UUID id, ProjectCommand cmd) {
        projectAccess.require(id, ProjectRole.MANAGER);
        Project p = load(id);
        if (cmd.version() == null || cmd.version().longValue() != p.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The project was modified by someone else. Reload and try again.");
        }
        String statusBefore = p.getStatus().name();
        UUID owner = cmd.ownerUserId() == null ? p.getOwnerUserId() : cmd.ownerUserId();
        apply(p, cmd, owner);
        projects.saveAndFlush(p);
        if (!owner.equals(p.getOwnerUserId()) || projectMembers.findByCompanyIdAndProjectIdAndUserId(p.getCompanyId(), p.getId(), owner).isEmpty()) {
            upsertMember(p, owner, ProjectMember.Role.MANAGER);
        }
        audit.record("project.updated", "project", p.getId(), "Updated project " + p.getName(),
                Map.of("statusBefore", statusBefore, "statusAfter", p.getStatus().name()));
        return view(p, projectAccess.roleOf(p), ownerNames(p.getCompanyId(), List.of(p)), departmentNames(p.getCompanyId()));
    }

    @Transactional
    public void delete(UUID id) {
        access.require("project:delete");
        Project p = load(id);
        events.publishEvent(new ScopedResourceDeletedEvent(p.getCompanyId(), ScopeType.PROJECT, p.getId()));
        try {
            projects.delete(p);
            projects.flush();
        } catch (DataIntegrityViolationException e) {
            throw ErpException.conflict("PROJECT_HAS_TASKS", "The project has tasks; cancel or complete it instead");
        }
        audit.record("project.deleted", "project", p.getId(), "Deleted project " + p.getName(), Map.of("code", p.getCode()));
    }

    // ---------------------------------------------------------------- members

    @Transactional(readOnly = true)
    public List<MemberView> members(UUID projectId) {
        projectAccess.require(projectId, ProjectRole.VIEWER);
        Project p = load(projectId);
        List<ProjectMember> list = projectMembers.findByCompanyIdAndProjectIdOrderByCreatedAtAsc(p.getCompanyId(), p.getId());
        Map<UUID, MemberDirectory.MemberInfo> info = members.find(p.getCompanyId(),
                list.stream().map(ProjectMember::getUserId).toList());
        return list.stream().map(m -> {
            var i = info.get(m.getUserId());
            return new MemberView(m.getUserId(), i == null ? null : i.fullName(), i == null ? null : i.email(), m.getRole().name(),
                    m.getUserId().equals(p.getOwnerUserId()), i != null && i.active());
        }).toList();
    }

    @Transactional
    public List<MemberView> setMember(UUID projectId, UUID userId, ProjectMember.Role role) {
        projectAccess.require(projectId, ProjectRole.MANAGER);
        Project p = load(projectId);
        if (userId.equals(p.getOwnerUserId()) && role != ProjectMember.Role.MANAGER) {
            throw ErpException.unprocessable("OWNER_MUST_BE_MANAGER", "The project owner must stay a manager");
        }
        if (!members.isActiveMember(p.getCompanyId(), userId)) {
            throw ErpException.badRequest("INVALID_USER", "The user must be an active member of the company");
        }
        upsertMember(p, userId, role);
        audit.record("project.member_set", "project", p.getId(), "Set project member role",
                Map.of("userId", userId.toString(), "role", role.name()));
        return members(projectId);
    }

    @Transactional
    public List<MemberView> removeMember(UUID projectId, UUID userId) {
        projectAccess.require(projectId, ProjectRole.MANAGER);
        Project p = load(projectId);
        if (userId.equals(p.getOwnerUserId())) {
            throw ErpException.unprocessable("CANNOT_REMOVE_OWNER", "Change the project owner before removing them");
        }
        projectMembers.findByCompanyIdAndProjectIdAndUserId(p.getCompanyId(), p.getId(), userId).ifPresent(projectMembers::delete);
        audit.record("project.member_removed", "project", p.getId(), "Removed project member", Map.of("userId", userId.toString()));
        return members(projectId);
    }

    // ---------------------------------------------------------------- milestones

    @Transactional(readOnly = true)
    public List<MilestoneView> milestones(UUID projectId) {
        projectAccess.require(projectId, ProjectRole.VIEWER);
        return milestones.findByCompanyIdAndProjectIdOrderByDueDateAsc(access.requireCompanyId(), projectId).stream()
                .map(MilestoneView::of).toList();
    }

    @Transactional
    public MilestoneView saveMilestone(UUID projectId, UUID milestoneId, String name, String description, LocalDate dueDate,
            Milestone.Status status, Long version) {
        projectAccess.require(projectId, ProjectRole.MANAGER);
        UUID companyId = access.requireCompanyId();
        Milestone m;
        if (milestoneId == null) {
            m = new Milestone(companyId, projectId);
        } else {
            m = milestones.findByIdAndCompanyIdAndProjectId(milestoneId, companyId, projectId)
                    .orElseThrow(() -> ErpException.notFound("milestone"));
            if (version == null || version.longValue() != m.getVersion()) {
                throw ErpException.conflict("CONCURRENT_MODIFICATION", "The milestone was modified by someone else. Reload and try again.");
            }
        }
        m.update(name, description, dueDate, status, clock.instant());
        milestones.saveAndFlush(m);
        audit.record(milestoneId == null ? "project.milestone_created" : "project.milestone_updated", "project", projectId,
                "Saved milestone " + m.getName(), Map.of("milestoneId", m.getId().toString(), "status", m.getStatus().name()));
        return MilestoneView.of(m);
    }

    @Transactional
    public void deleteMilestone(UUID projectId, UUID milestoneId) {
        projectAccess.require(projectId, ProjectRole.MANAGER);
        Milestone m = milestones.findByIdAndCompanyIdAndProjectId(milestoneId, access.requireCompanyId(), projectId)
                .orElseThrow(() -> ErpException.notFound("milestone"));
        milestones.delete(m);
        audit.record("project.milestone_deleted", "project", projectId, "Deleted milestone " + m.getName(), Map.of());
    }

    // ----------------------------------------------------------------

    private void upsertMember(Project p, UUID userId, ProjectMember.Role role) {
        ProjectMember m = projectMembers.findByCompanyIdAndProjectIdAndUserId(p.getCompanyId(), p.getId(), userId).orElse(null);
        if (m == null) {
            projectMembers.save(new ProjectMember(p.getCompanyId(), p.getId(), userId, role, CurrentUser.id(), clock.instant()));
        } else {
            m.setRole(role);
            projectMembers.save(m);
        }
    }

    private void apply(Project p, ProjectCommand cmd, UUID owner) {
        UUID companyId = p.getCompanyId();
        if (cmd.startDate() != null && cmd.dueDate() != null && cmd.dueDate().isBefore(cmd.startDate())) {
            throw ErpException.badRequest("INVALID_DATES", "Due date must not be before start date");
        }
        if (cmd.departmentId() != null && !organization.departmentExists(companyId, cmd.departmentId())) {
            throw ErpException.badRequest("INVALID_DEPARTMENT", "Department does not belong to this company");
        }
        if (!Objects.equals(owner, p.getOwnerUserId()) || p.getVersion() == null) {
            if (!members.isActiveMember(companyId, owner)) {
                throw ErpException.badRequest("INVALID_OWNER", "The project owner must be an active member of the company");
            }
        }
        p.update(cmd.name(), cmd.description(), cmd.status(), cmd.priority(), cmd.startDate(), cmd.dueDate(), cmd.departmentId(), owner);
    }

    private Project load(UUID id) {
        return projects.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("project"));
    }

    private Map<UUID, String> ownerNames(UUID companyId, List<Project> list) {
        Set<UUID> ids = new HashSet<>();
        list.forEach(p -> ids.add(p.getOwnerUserId()));
        return members.find(companyId, ids).entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().fullName()));
    }

    private Map<UUID, String> departmentNames(UUID companyId) {
        return organization.departments(companyId).stream()
                .collect(Collectors.toMap(OrganizationDirectory.DepartmentSummary::id, OrganizationDirectory.DepartmentSummary::name));
    }

    private static ProjectView view(Project p, ProjectRole role, Map<UUID, String> owners, Map<UUID, String> departments) {
        int progress = p.getTaskTotal() == 0 ? 0 : Math.round(100f * p.getTaskDone() / p.getTaskTotal());
        return new ProjectView(p.getId(), p.getCode(), p.getName(), p.getDescription(), p.getStatus().name(), p.getPriority().name(),
                p.getStartDate(), p.getDueDate(), p.getDepartmentId(), departments.get(p.getDepartmentId()), p.getOwnerUserId(),
                owners.get(p.getOwnerUserId()), p.getTaskTotal(), p.getTaskDone(), progress, role.name(),
                p.getVersion() == null ? 0 : p.getVersion(), p.getCreatedAt(), p.getUpdatedAt());
    }
}
