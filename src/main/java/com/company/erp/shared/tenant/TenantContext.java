package com.company.erp.shared.tenant;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.company.erp.shared.security.ScopeType;

/**
 * Per-request tenant information resolved and verified by the access module from the
 * {@code X-Company-Id} header. Never populated from request bodies.
 */
public final class TenantContext {

    public static final String HEADER = "X-Company-Id";

    private static final ThreadLocal<Tenant> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(Tenant tenant) {
        CURRENT.set(tenant);
    }

    public static Optional<Tenant> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static Optional<UUID> companyId() {
        return current().map(Tenant::companyId);
    }

    public static void clear() {
        CURRENT.remove();
    }

    public record Grant(String permission, ScopeType scopeType, UUID scopeId) {
    }

    /**
     * @param membershipId null when a super admin operates on a company without membership
     */
    public record Tenant(UUID companyId, UUID membershipId, boolean superAdmin, List<Grant> grants) {
    }
}
