package com.company.erp.modules.access.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import com.company.erp.shared.security.ScopeType;

/** Grants a role to a membership, company-wide or restricted to one resource (branch, store, ...). */
@Entity
@Table(name = "role_assignments")
public class RoleAssignment {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "membership_id", nullable = false, updatable = false)
    private Membership membership;

    @Column(name = "role_id", nullable = false, updatable = false)
    private UUID roleId;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope_type", nullable = false, length = 20, updatable = false)
    private ScopeType scopeType;

    @Column(name = "scope_id", updatable = false)
    private UUID scopeId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    protected RoleAssignment() {
    }

    RoleAssignment(Membership membership, UUID roleId, ScopeType scopeType, UUID scopeId, UUID createdBy) {
        this.id = UUID.randomUUID();
        this.membership = membership;
        this.roleId = roleId;
        this.scopeType = scopeType;
        this.scopeId = scopeType == ScopeType.COMPANY ? null : scopeId;
        this.createdAt = Instant.now();
        this.createdBy = createdBy;
    }

    boolean matches(UUID roleId, ScopeType scopeType, UUID scopeId) {
        return this.roleId.equals(roleId) && this.scopeType == scopeType
                && Objects.equals(this.scopeId, scopeType == ScopeType.COMPANY ? null : scopeId);
    }

    public UUID getId() { return id; }
    public UUID getRoleId() { return roleId; }
    public ScopeType getScopeType() { return scopeType; }
    public UUID getScopeId() { return scopeId; }
    public Instant getCreatedAt() { return createdAt; }
}
