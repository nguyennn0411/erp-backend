package com.company.erp.modules.kpi.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;

/** Append-only progress update of a KPI goal. */
@Entity
@Immutable
@Table(name = "kpi_check_ins")
public class KpiCheckIn {

    @Id
    private UUID id;

    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "goal_id", nullable = false)
    private UUID goalId;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal value;

    @Column(length = 1000)
    private String note;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected KpiCheckIn() {
    }

    public KpiCheckIn(UUID companyId, UUID goalId, BigDecimal value, String note, UUID createdBy, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.companyId = companyId;
        this.goalId = goalId;
        this.value = value;
        this.note = note == null || note.isBlank() ? null : note.trim();
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getGoalId() { return goalId; }
    public BigDecimal getValue() { return value; }
    public String getNote() { return note; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
