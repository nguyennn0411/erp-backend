package com.company.erp.modules.organization;

import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.PermissionDeniedException;
import com.company.erp.shared.security.ScopeType;

/**
 * Resource-level authorization by department, shared by the HR modules. A permission granted company-wide
 * covers every department; a permission granted at DEPARTMENT scope covers that department and all of its
 * sub-departments (a manager of "Sales" also manages "Sales / North").
 */
@Component
public class DepartmentAccess {

    /** Which departments a permission covers for the current user. */
    public record DepartmentFilter(boolean all, Set<UUID> ids) {
        public boolean allows(UUID departmentId) {
            return all || (departmentId != null && ids.contains(departmentId));
        }

        public boolean none() {
            return !all && ids.isEmpty();
        }
    }

    private final AccessControl access;
    private final OrganizationDirectory organization;

    public DepartmentAccess(AccessControl access, OrganizationDirectory organization) {
        this.access = access;
        this.organization = organization;
    }

    public DepartmentFilter filter(String permission) {
        if (access.has(permission)) {
            return new DepartmentFilter(true, Set.of());
        }
        Set<UUID> scoped = access.scopedResourceIds(permission, ScopeType.DEPARTMENT);
        if (scoped.isEmpty()) {
            return new DepartmentFilter(false, Set.of());
        }
        return new DepartmentFilter(false, organization.withDescendants(access.requireCompanyId(), scoped));
    }

    public boolean canAccess(String permission, UUID departmentId) {
        return filter(permission).allows(departmentId);
    }

    public void require(String permission, UUID departmentId) {
        if (!canAccess(permission, departmentId)) {
            throw new PermissionDeniedException(permission);
        }
    }

    /** Requires the permission at least for some department (to list). */
    public DepartmentFilter requireAny(String permission) {
        DepartmentFilter f = filter(permission);
        if (f.none()) {
            throw new PermissionDeniedException(permission);
        }
        return f;
    }
}
