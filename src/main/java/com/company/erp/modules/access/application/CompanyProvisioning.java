package com.company.erp.modules.access.application;

import java.util.List;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.company.erp.modules.access.domain.Membership;
import com.company.erp.modules.access.domain.Permission;
import com.company.erp.modules.access.domain.Role;
import com.company.erp.modules.access.repository.MembershipRepository;
import com.company.erp.modules.access.repository.PermissionRepository;
import com.company.erp.modules.access.repository.RoleRepository;
import com.company.erp.modules.company.BranchDeletedEvent;
import com.company.erp.modules.company.CompanyCreatedEvent;
import com.company.erp.shared.security.ScopeType;
import com.company.erp.shared.security.ScopedResourceDeletedEvent;

/** Reacts to company module events inside the publishing transaction (atomic provisioning). */
@Component
class CompanyProvisioning {

    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final MembershipRepository memberships;

    CompanyProvisioning(RoleRepository roles, PermissionRepository permissions, MembershipRepository memberships) {
        this.roles = roles;
        this.permissions = permissions;
        this.memberships = memberships;
    }

    @EventListener
    void onCompanyCreated(CompanyCreatedEvent event) {
        List<String> all = permissions.findAll().stream().map(Permission::getCode).toList();
        Role owner = roles.save(new Role(event.companyId(), Role.OWNER, "Chủ sở hữu công ty",
                "Toàn quyền trong công ty", true, all));
        for (RoleTemplates.Template t : RoleTemplates.TEMPLATES) {
            roles.save(new Role(event.companyId(), t.code(), t.name(), t.description(), true,
                    t.permissions().stream().filter(all::contains).toList()));
        }
        Membership m = new Membership(event.companyId(), event.ownerUserId(), null);
        m.assign(owner.getId(), ScopeType.COMPANY, null, event.ownerUserId());
        memberships.save(m);
    }

    @EventListener
    void onBranchDeleted(BranchDeletedEvent event) {
        memberships.deleteScopedAssignments(event.companyId(), ScopeType.BRANCH.name(), event.branchId());
    }

    @EventListener
    void onScopedResourceDeleted(ScopedResourceDeletedEvent event) {
        memberships.deleteScopedAssignments(event.companyId(), event.scopeType().name(), event.scopeId());
    }
}
