package com.company.erp.shared.security;

import java.util.UUID;

/**
 * Published (synchronously, inside the deleting transaction) when a resource that can be used as a role
 * assignment scope is deleted, so the access module removes the now dangling scoped assignments.
 */
public record ScopedResourceDeletedEvent(UUID companyId, ScopeType scopeType, UUID scopeId) {
}
