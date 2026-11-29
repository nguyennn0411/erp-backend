package com.company.erp.shared.security;

import java.util.Set;
import java.util.UUID;

/**
 * Authorization port used by every business module. Implemented by the access module; modules depend
 * only on this interface so there is no dependency cycle between business modules and RBAC.
 *
 * <p>Permission codes follow {@code resource:action}, with actions read, create, update, delete, approve,
 * export, manage. {@code resource:manage} implies every action on the resource.
 */
public interface AccessControl {

    /** Active company of the current request (from the {@code X-Company-Id} header, verified). */
    UUID requireCompanyId();

    /** True if the user holds the permission at company scope. */
    boolean has(String permission);

    /** True if the user holds the permission at company scope or at the given resource scope. */
    boolean has(String permission, ScopeType scopeType, UUID scopeId);

    /** Ids of resources of the given type the user holds the permission for (non company-wide grants). */
    Set<UUID> scopedResourceIds(String permission, ScopeType scopeType);

    /** True if the user holds the permission at any scope. */
    boolean hasAnyScope(String permission);

    /** All company-scoped permissions of the user, expanded (manage implies all actions). */
    Set<String> companyPermissions();

    default void require(String permission) {
        if (!has(permission)) {
            throw new PermissionDeniedException(permission);
        }
    }

    default void require(String permission, ScopeType scopeType, UUID scopeId) {
        if (!has(permission, scopeType, scopeId)) {
            throw new PermissionDeniedException(permission);
        }
    }

    default void requireSuperAdmin() {
        if (!CurrentUser.require().superAdmin()) {
            throw new PermissionDeniedException("platform:manage");
        }
    }
}
