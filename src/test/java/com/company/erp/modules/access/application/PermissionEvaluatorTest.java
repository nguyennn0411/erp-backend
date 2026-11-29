package com.company.erp.modules.access.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AuthenticatedUser;
import com.company.erp.shared.security.PermissionDeniedException;
import com.company.erp.shared.security.ScopeType;
import com.company.erp.shared.tenant.TenantContext;
import com.company.erp.shared.tenant.TenantContext.Grant;

class PermissionEvaluatorTest {

    private final PermissionEvaluator evaluator = new PermissionEvaluator();
    private final UUID company = UUID.randomUUID();
    private final UUID branchA = UUID.randomUUID();
    private final UUID branchB = UUID.randomUUID();

    @BeforeEach
    void authenticate() {
        var user = new AuthenticatedUser(UUID.randomUUID(), "u@x.vn", "U", false, false, false);
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
    }

    @AfterEach
    void clear() {
        TenantContext.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void manageCoversEveryActionOfSameResourceOnly() {
        assertThat(PermissionEvaluator.covers("branch:manage", "branch:delete")).isTrue();
        assertThat(PermissionEvaluator.covers("branch:manage", "member:delete")).isFalse();
        assertThat(PermissionEvaluator.covers("branch:read", "branch:update")).isFalse();
        assertThat(PermissionEvaluator.expand(List.of("role:manage"))).contains("role:read", "role:create", "role:delete");
    }

    @Test
    void companyScopedGrantAppliesToEveryResource() {
        TenantContext.set(new TenantContext.Tenant(company, UUID.randomUUID(), false,
                List.of(new Grant("branch:update", ScopeType.COMPANY, null))));
        assertThat(evaluator.has("branch:update")).isTrue();
        assertThat(evaluator.has("branch:update", ScopeType.BRANCH, branchA)).isTrue();
        assertThat(evaluator.has("branch:delete")).isFalse();
    }

    @Test
    void branchScopedGrantAppliesOnlyToThatBranch() {
        TenantContext.set(new TenantContext.Tenant(company, UUID.randomUUID(), false,
                List.of(new Grant("branch:update", ScopeType.BRANCH, branchA))));
        assertThat(evaluator.has("branch:update")).isFalse();
        assertThat(evaluator.has("branch:update", ScopeType.BRANCH, branchA)).isTrue();
        assertThat(evaluator.has("branch:update", ScopeType.BRANCH, branchB)).isFalse();
        assertThat(evaluator.scopedResourceIds("branch:update", ScopeType.BRANCH)).containsExactly(branchA);
        assertThatThrownBy(() -> evaluator.require("branch:update", ScopeType.BRANCH, branchB))
                .isInstanceOf(PermissionDeniedException.class);
    }

    @Test
    void superAdminHasEverything() {
        TenantContext.set(new TenantContext.Tenant(company, null, true, List.of()));
        assertThat(evaluator.has("role:delete")).isTrue();
    }

    @Test
    void missingTenantContextIsRejected() {
        assertThatThrownBy(() -> evaluator.has("company:read"))
                .isInstanceOf(ErpException.class).hasFieldOrPropertyWithValue("code", "COMPANY_CONTEXT_REQUIRED");
    }
}
