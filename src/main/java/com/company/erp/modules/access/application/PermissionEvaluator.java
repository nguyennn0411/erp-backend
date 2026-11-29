package com.company.erp.modules.access.application;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.ScopeType;
import com.company.erp.shared.tenant.TenantContext;
import com.company.erp.shared.tenant.TenantContext.Grant;
import com.company.erp.shared.tenant.TenantContext.Tenant;

/** {@link AccessControl} implementation evaluating the verified grants of the current request. */
@Component
public class PermissionEvaluator implements AccessControl {

    public static final Set<String> ACTIONS = Set.of("read", "create", "update", "delete", "approve", "export", "manage");

    @Override
    public UUID requireCompanyId() {
        return tenant().companyId();
    }

    @Override
    public boolean has(String permission) {
        Tenant t = tenant();
        if (t.superAdmin()) return true;
        return t.grants().stream().anyMatch(g -> g.scopeType() == ScopeType.COMPANY && covers(g.permission(), permission));
    }

    @Override
    public boolean has(String permission, ScopeType scopeType, UUID scopeId) {
        Tenant t = tenant();
        if (t.superAdmin()) return true;
        return t.grants().stream().anyMatch(g -> covers(g.permission(), permission)
                && (g.scopeType() == ScopeType.COMPANY || (g.scopeType() == scopeType && scopeId.equals(g.scopeId()))));
    }

    @Override
    public Set<UUID> scopedResourceIds(String permission, ScopeType scopeType) {
        return tenant().grants().stream()
                .filter(g -> g.scopeType() == scopeType && covers(g.permission(), permission))
                .map(Grant::scopeId).collect(Collectors.toSet());
    }

    @Override
    public boolean hasAnyScope(String permission) {
        Tenant t = tenant();
        return t.superAdmin() || t.grants().stream().anyMatch(g -> covers(g.permission(), permission));
    }

    @Override
    public Set<String> companyPermissions() {
        Tenant t = tenant();
        return expand(t.grants().stream().filter(g -> g.scopeType() == ScopeType.COMPANY).map(Grant::permission).toList());
    }

    /** {@code granted} covers {@code required} if equal, or if granted is {@code <resource>:manage}. */
    public static boolean covers(String granted, String required) {
        if (granted.equals(required)) return true;
        int i = granted.indexOf(':');
        int j = required.indexOf(':');
        return i > 0 && j > 0 && granted.endsWith(":manage") && granted.substring(0, i).equals(required.substring(0, j));
    }

    public static boolean coversAll(Collection<String> granted, Collection<String> required) {
        return required.stream().allMatch(r -> granted.stream().anyMatch(g -> covers(g, r)));
    }

    /** Expands manage permissions to every concrete action. */
    public static Set<String> expand(Collection<String> codes) {
        Set<String> out = new HashSet<>(codes);
        for (String c : codes) {
            if (c.endsWith(":manage")) {
                String resource = c.substring(0, c.indexOf(':'));
                ACTIONS.forEach(a -> out.add(resource + ":" + a));
            }
        }
        return out;
    }

    private static Tenant tenant() {
        CurrentUser.require();
        return TenantContext.current().orElseThrow(() -> ErpException.badRequest("COMPANY_CONTEXT_REQUIRED",
                "Select a company (X-Company-Id header) for this operation"));
    }
}
