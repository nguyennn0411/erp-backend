package com.company.erp.modules.access.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;
import com.company.erp.shared.security.ScopeType;

/** A user's membership in a company. Aggregate root for the member's role assignments. */
@Entity
@Table(name = "company_memberships")
public class Membership extends BaseEntity {

    public enum Status { ACTIVE, SUSPENDED }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(name = "job_title", length = 150)
    private String jobTitle;

    @Column(name = "joined_at", nullable = false)
    private Instant joinedAt;

    @OneToMany(mappedBy = "membership", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<RoleAssignment> assignments = new ArrayList<>();

    protected Membership() {
    }

    public Membership(UUID companyId, UUID userId, String jobTitle) {
        this.companyId = companyId;
        this.userId = userId;
        this.jobTitle = jobTitle;
        this.joinedAt = Instant.now();
    }

    public void assign(UUID roleId, ScopeType scopeType, UUID scopeId, UUID assignedBy) {
        boolean exists = assignments.stream().anyMatch(a -> a.matches(roleId, scopeType, scopeId));
        if (!exists) {
            assignments.add(new RoleAssignment(this, roleId, scopeType, scopeId, assignedBy));
        }
    }

    public void clearAssignments() {
        assignments.clear();
    }

    public void removeAssignmentsForScope(ScopeType scopeType, UUID scopeId) {
        assignments.removeIf(a -> a.getScopeType() == scopeType && scopeId.equals(a.getScopeId()));
    }

    public void update(String jobTitle, Status status) {
        this.jobTitle = jobTitle;
        if (status != null) {
            this.status = status;
        }
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getUserId() { return userId; }
    public Status getStatus() { return status; }
    public String getJobTitle() { return jobTitle; }
    public Instant getJoinedAt() { return joinedAt; }
    public List<RoleAssignment> getAssignments() { return List.copyOf(assignments); }
}
