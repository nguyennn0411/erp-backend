package com.company.erp.modules.access.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.access.MemberStatistics;
import com.company.erp.modules.access.domain.Membership;
import com.company.erp.modules.access.domain.Role;
import com.company.erp.modules.access.repository.MemberQueryRepository;
import com.company.erp.modules.access.repository.MembershipRepository;
import com.company.erp.modules.access.repository.PermissionRepository;
import com.company.erp.modules.access.repository.RoleRepository;
import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.company.CompanyDirectory.CompanySummary;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.ScopeType;
import com.company.erp.shared.tenant.TenantContext;

/** "What can I access?" queries used by the frontend shell (company switcher, menu, guards). */
@Service
public class MyAccessService implements MemberStatistics {

    public record MyCompany(UUID id, String code, String name, boolean member, List<String> roles, boolean requireMfa) {
    }

    public record ScopedGrant(String permission, ScopeType scopeType, UUID scopeId) {
    }

    public record MyAccess(UUID companyId, String companyName, boolean superAdmin, List<String> roles,
            List<String> permissions, List<ScopedGrant> scopedGrants) {
    }

    private final MembershipRepository memberships;
    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final CompanyDirectory companies;
    private final MemberQueryRepository memberQueries;
    private final AccessControl access;

    public MyAccessService(MembershipRepository memberships, RoleRepository roles, PermissionRepository permissions,
            CompanyDirectory companies, MemberQueryRepository memberQueries, AccessControl access) {
        this.memberships = memberships;
        this.roles = roles;
        this.permissions = permissions;
        this.companies = companies;
        this.memberQueries = memberQueries;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public List<MyCompany> myCompanies() {
        var user = CurrentUser.require();
        List<Membership> mine = memberships.findByUserIdAndStatus(user.id(), Membership.Status.ACTIVE);
        Map<UUID, Membership> byCompany = mine.stream().collect(Collectors.toMap(Membership::getCompanyId, Function.identity()));
        List<CompanySummary> list = user.superAdmin() ? companies.findAllActive()
                : companies.findAllByIds(byCompany.keySet()).stream().filter(CompanySummary::active).toList();
        List<MyCompany> out = new ArrayList<>();
        for (CompanySummary c : list) {
            Membership m = byCompany.get(c.id());
            List<String> roleNames = m == null ? List.of() : roleNames(m);
            out.add(new MyCompany(c.id(), c.code(), c.name(), m != null, roleNames, c.requireMfa()));
        }
        out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return out;
    }

    @Transactional(readOnly = true)
    public MyAccess myAccess() {
        UUID companyId = access.requireCompanyId();
        TenantContext.Tenant tenant = TenantContext.current().orElseThrow();
        String name = companies.findById(companyId).map(CompanySummary::name).orElse("");
        Set<String> perms;
        List<String> roleNames;
        if (tenant.superAdmin()) {
            perms = new TreeSet<>(permissions.findAll().stream().map(p -> p.getCode()).toList());
            perms = new TreeSet<>(PermissionEvaluator.expand(perms));
        } else {
            perms = new TreeSet<>(access.companyPermissions());
        }
        roleNames = tenant.membershipId() == null ? List.of()
                : memberships.findById(tenant.membershipId()).map(this::roleNames).orElse(List.of());
        List<ScopedGrant> scoped = tenant.grants().stream().filter(g -> g.scopeType() != ScopeType.COMPANY)
                .map(g -> new ScopedGrant(g.permission(), g.scopeType(), g.scopeId())).toList();
        return new MyAccess(companyId, name, tenant.superAdmin(), roleNames, List.copyOf(perms), scoped);
    }

    @Override
    @Transactional(readOnly = true)
    public Stats forCompany(UUID companyId) {
        long total = memberships.countByCompanyId(companyId);
        long active = memberships.countByCompanyIdAndStatus(companyId, Membership.Status.ACTIVE);
        long suspended = memberships.countByCompanyIdAndStatus(companyId, Membership.Status.SUSPENDED);
        long mfa = memberQueries.countMfaEnabled(companyId);
        long roleCount = roles.findByCompanyIdOrderBySystemRoleDescNameAsc(companyId).size();
        return new Stats(total, active, suspended, mfa, roleCount);
    }

    private List<String> roleNames(Membership m) {
        Map<UUID, Role> idx = roles.findByCompanyIdOrderBySystemRoleDescNameAsc(m.getCompanyId()).stream()
                .collect(Collectors.toMap(Role::getId, Function.identity()));
        return m.getAssignments().stream().map(a -> idx.get(a.getRoleId())).filter(r -> r != null)
                .map(Role::getName).distinct().toList();
    }
}
