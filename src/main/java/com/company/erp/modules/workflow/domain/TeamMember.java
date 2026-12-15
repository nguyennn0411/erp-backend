package com.company.erp.modules.workflow.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** Role of a company member in the operations team (F26 tab 09): who does, who may QC, who may approve. */
@Entity
@Table(name = "wf_team_members")
public class TeamMember extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "role_code", nullable = false, length = 10)
    private RoleCode roleCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "department", nullable = false, length = 10)
    private Department department;

    @Column(name = "can_review", nullable = false)
    private boolean canReview;

    @Column(name = "can_approve", nullable = false)
    private boolean canApprove;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    protected TeamMember() {
    }

    public TeamMember(UUID companyId, UUID userId) {
        this.companyId = companyId;
        this.userId = userId;
    }

    public void configure(RoleCode role, Department department, boolean canReview, boolean canApprove, boolean active) {
        this.roleCode = role;
        this.department = department;
        this.canReview = canReview;
        this.canApprove = canApprove;
        this.active = active;
    }

    /**
     * RACI-01: Ads staff may only QC the web SOPs WEB-12 / WEB-13; Content staff may only QC image and video SOPs
     * (MKT-IV…, except MKT-IV07). Every other role with the review right may QC anything.
     */
    public boolean mayReview(String sopRef) {
        if (!active || !canReview) return false;
        String sop = sopRef == null ? "" : sopRef.trim().toUpperCase();
        return switch (roleCode) {
            case ADS -> sop.equals("WEB-12") || sop.equals("WEB-13");
            case CT -> sop.startsWith("MKT-IV") && !sop.startsWith("MKT-IV07");
            default -> true;
        };
    }

    public boolean mayApprove() {
        return active && canApprove;
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getUserId() { return userId; }
    public RoleCode getRoleCode() { return roleCode; }
    public Department getDepartment() { return department; }
    public boolean isCanReview() { return canReview; }
    public boolean isCanApprove() { return canApprove; }
    public boolean isActive() { return active; }
}
