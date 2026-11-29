package com.company.erp.shared.security;

import java.util.UUID;

/**
 * Port that lets the access module validate scoped role assignments (e.g. "Department Manager @ Sales")
 * without depending on the modules that own the scope resources. Each owning module (organization for
 * departments, projects for projects) contributes one implementation.
 */
public interface ScopeTargetValidator {

    ScopeType scopeType();

    /** True if the resource exists and belongs to the company. */
    boolean exists(UUID companyId, UUID scopeId);
}
