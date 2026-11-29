package com.company.erp.modules.projects.application;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.projects.ProjectDirectory;
import com.company.erp.modules.projects.domain.Project;
import com.company.erp.modules.projects.domain.ProjectMember;
import com.company.erp.modules.projects.repository.ProjectMemberRepository;
import com.company.erp.modules.projects.repository.ProjectRepository;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.PermissionDeniedException;
import com.company.erp.shared.security.ScopeTargetValidator;
import com.company.erp.shared.security.ScopeType;

@Service
class ProjectAccessService implements ProjectDirectory, ScopeTargetValidator {

    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final AccessControl access;

    ProjectAccessService(ProjectRepository projects, ProjectMemberRepository members, AccessControl access) {
        this.projects = projects;
        this.members = members;
        this.access = access;
    }

    @Override
    public ScopeType scopeType() {
        return ScopeType.PROJECT;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean exists(UUID companyId, UUID scopeId) {
        return scopeId != null && projects.existsByIdAndCompanyId(scopeId, companyId);
    }

    @Override
    @Transactional(readOnly = true)
    public ProjectInfo require(UUID projectId, ProjectRole minimum) {
        Project p = projects.findByIdAndCompanyId(projectId, access.requireCompanyId())
                .orElseThrow(() -> ErpException.notFound("project"));
        ProjectRole role = roleOf(p);
        if (role == ProjectRole.NONE) {
            // existence of projects the user cannot see is not disclosed
            throw ErpException.notFound("project");
        }
        if (!role.atLeast(minimum)) {
            throw new PermissionDeniedException("project:" + (minimum == ProjectRole.MANAGER ? "update" : "read"));
        }
        return info(p, role);
    }

    ProjectRole roleOf(Project p) {
        ProjectRole role = ProjectRole.NONE;
        if (access.has("project:update", ScopeType.PROJECT, p.getId())) return ProjectRole.MANAGER;
        if (access.has("project:read", ScopeType.PROJECT, p.getId())) role = ProjectRole.VIEWER;
        ProjectMember m = members.findByCompanyIdAndProjectIdAndUserId(p.getCompanyId(), p.getId(), CurrentUser.id()).orElse(null);
        if (m != null) {
            ProjectRole r = switch (m.getRole()) {
                case MANAGER -> ProjectRole.MANAGER;
                case MEMBER -> ProjectRole.MEMBER;
                case VIEWER -> ProjectRole.VIEWER;
            };
            if (r.atLeast(role)) role = r;
        }
        return role;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> visibleProjectIds() {
        if (access.has("project:read")) return null;
        UUID companyId = access.requireCompanyId();
        Set<UUID> ids = new HashSet<>(members.projectIdsOf(companyId, CurrentUser.id()));
        ids.addAll(access.scopedResourceIds("project:read", ScopeType.PROJECT));
        ids.addAll(access.scopedResourceIds("project:update", ScopeType.PROJECT));
        return ids;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, ProjectInfo> find(Collection<UUID> projectIds) {
        if (projectIds == null || projectIds.isEmpty()) return Map.of();
        return projects.findByCompanyIdAndIdIn(access.requireCompanyId(), projectIds).stream()
                .collect(Collectors.toMap(Project::getId, p -> info(p, roleOf(p))));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isMember(UUID projectId, UUID userId) {
        return members.findByCompanyIdAndProjectIdAndUserId(access.requireCompanyId(), projectId, userId).isPresent();
    }

    @Override
    @Transactional
    public int nextTaskNumber(UUID projectId) {
        Integer n = projects.nextTaskNumber(access.requireCompanyId(), projectId);
        if (n == null) throw ErpException.notFound("project");
        return n;
    }

    @Override
    @Transactional
    public void updateTaskCounts(UUID projectId, int total, int done) {
        projects.updateTaskCounts(access.requireCompanyId(), projectId, total, done);
    }

    @Override
    @Transactional(readOnly = true)
    public long countActive(UUID companyId) {
        return projects.countByCompanyIdAndStatus(companyId, Project.Status.ACTIVE);
    }

    static ProjectInfo info(Project p, ProjectRole role) {
        return new ProjectInfo(p.getId(), p.getCode(), p.getName(), p.getStatus().name(), role);
    }
}
