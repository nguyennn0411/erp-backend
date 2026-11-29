package com.company.erp.modules.projects;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Public API of the projects module used by tasks: project-level authorization, membership and task
 * numbering. The effective role combines company RBAC and project membership:
 * <ul>
 * <li>MANAGER: company-wide or project-scoped {@code project:update}/{@code project:manage}, or a MANAGER member</li>
 * <li>MEMBER: a MEMBER of the project (creates tasks, works on assigned tasks)</li>
 * <li>VIEWER: {@code project:read} (company-wide or project-scoped) or a VIEWER member</li>
 * </ul>
 */
public interface ProjectDirectory {

    enum ProjectRole {
        NONE, VIEWER, MEMBER, MANAGER;

        public boolean atLeast(ProjectRole other) {
            return compareTo(other) >= 0;
        }
    }

    record ProjectInfo(UUID id, String code, String name, String status, ProjectRole role) {
        public boolean closed() {
            return "COMPLETED".equals(status) || "CANCELLED".equals(status);
        }
    }

    /** Loads the project in the current company (404 otherwise) and requires the role (403 otherwise). */
    ProjectInfo require(UUID projectId, ProjectRole minimum);

    /** Ids of projects the current user can see; null means every project of the company. */
    Set<UUID> visibleProjectIds();

    Map<UUID, ProjectInfo> find(Collection<UUID> projectIds);

    boolean isMember(UUID projectId, UUID userId);

    /** Allocates the next task number of a project (row-locked, gap-free per project). */
    int nextTaskNumber(UUID projectId);

    /** Denormalized progress counters maintained by the tasks module. */
    void updateTaskCounts(UUID projectId, int total, int done);

    long countActive(UUID companyId);
}
