package com.company.erp.modules.projects.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "project_members")
public class ProjectMember {

    public enum Role { MANAGER, MEMBER, VIEWER }

    @Id
    private UUID id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    @Column(name = "added_by", updatable = false)
    private UUID addedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ProjectMember() {
    }

    public ProjectMember(UUID companyId, UUID projectId, UUID userId, Role role, UUID addedBy, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.companyId = companyId;
        this.projectId = projectId;
        this.userId = userId;
        this.role = role;
        this.addedBy = addedBy;
        this.createdAt = createdAt;
    }

    public void setRole(Role role) {
        this.role = role;
    }

    public UUID getId() { return id; }
    public UUID getCompanyId() { return companyId; }
    public UUID getProjectId() { return projectId; }
    public UUID getUserId() { return userId; }
    public Role getRole() { return role; }
    public Instant getCreatedAt() { return createdAt; }
}
