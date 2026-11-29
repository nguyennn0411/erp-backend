package com.company.erp.modules.organization;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Public read API of the organization module. */
public interface OrganizationDirectory {

    boolean departmentExists(UUID companyId, UUID departmentId);

    boolean positionExists(UUID companyId, UUID positionId);

    /** All departments of the company (small, bounded set). */
    List<DepartmentSummary> departments(UUID companyId);

    /** The given departments plus all their descendants. */
    Set<UUID> withDescendants(UUID companyId, Collection<UUID> departmentIds);

    Map<UUID, String> positionNames(UUID companyId, Collection<UUID> positionIds);

    record DepartmentSummary(UUID id, UUID parentId, String code, String name, UUID managerUserId, String status) {
    }
}
