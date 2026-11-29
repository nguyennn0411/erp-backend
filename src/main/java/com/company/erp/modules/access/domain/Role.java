package com.company.erp.modules.access.domain;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** A company-specific role. System roles are provisioned from templates when a company is created. */
@Entity
@Table(name = "roles")
public class Role extends BaseEntity {

    public static final String OWNER = "OWNER";

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 50, updatable = false)
    private String code;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(name = "system_role", nullable = false, updatable = false)
    private boolean systemRole;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "role_permissions", joinColumns = @JoinColumn(name = "role_id"))
    @Column(name = "permission_code", nullable = false, length = 100)
    private Set<String> permissions = new HashSet<>();

    protected Role() {
    }

    public Role(UUID companyId, String code, String name, String description, boolean systemRole, Collection<String> permissions) {
        this.companyId = companyId;
        this.code = code;
        this.name = name;
        this.description = description;
        this.systemRole = systemRole;
        this.permissions.addAll(permissions);
    }

    public boolean isOwnerRole() {
        return systemRole && OWNER.equals(code);
    }

    public void rename(String name, String description) {
        this.name = name;
        this.description = description;
    }

    public void replacePermissions(Collection<String> codes) {
        this.permissions.clear();
        this.permissions.addAll(codes);
    }

    public UUID getCompanyId() { return companyId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public boolean isSystemRole() { return systemRole; }
    public Set<String> getPermissions() { return Set.copyOf(permissions); }
}
