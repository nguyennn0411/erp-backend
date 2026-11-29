package com.company.erp.modules.access.application;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.http.HttpStatus;

import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

/**
 * Privilege-escalation guard: a user may only grant (via roles or role assignments) permissions they
 * hold themselves at company scope. Super admins are exempt.
 */
final class PermissionGuard {

    private PermissionGuard() {
    }

    static void requireCanGrant(AccessControl access, Collection<String> permissions) {
        if (CurrentUser.require().superAdmin()) {
            return;
        }
        Set<String> mine = access.companyPermissions();
        Set<String> missing = new TreeSet<>();
        for (String p : permissions) {
            if (!PermissionEvaluator.coversAll(mine, Set.of(p))) {
                missing.add(p);
            }
        }
        if (!missing.isEmpty()) {
            throw new ErpException(HttpStatus.FORBIDDEN, "PRIVILEGE_ESCALATION",
                    "You cannot grant permissions you do not hold", Map.of("permissions", missing));
        }
    }
}
