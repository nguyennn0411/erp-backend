package com.company.erp.modules.kpi.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "kpi_goals")
public class KpiGoal extends BaseEntity {

    public enum Direction { HIGHER_IS_BETTER, LOWER_IS_BETTER }

    public enum Status { DRAFT, ACTIVE, COMPLETED, CANCELLED }

    /** Achievement is capped at 150% so a single overachieved goal cannot dominate the score. */
    public static final BigDecimal MAX_ACHIEVEMENT = new BigDecimal("1.5");

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(nullable = false, length = 7)
    private String period;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(length = 2000)
    private String description;

    @Column(length = 30)
    private String unit;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal target;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal actual = BigDecimal.ZERO;

    @Column(nullable = false, precision = 5, scale = 2)
    private BigDecimal weight;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Direction direction;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    protected KpiGoal() {
    }

    public KpiGoal(UUID companyId, UUID employeeId, UUID createdBy) {
        this.companyId = companyId;
        this.employeeId = employeeId;
        this.createdBy = createdBy;
    }

    public void update(String period, String title, String description, String unit, BigDecimal target, BigDecimal weight,
            Direction direction, Status status) {
        this.period = period;
        this.title = title.trim();
        this.description = description == null || description.isBlank() ? null : description.trim();
        this.unit = unit == null || unit.isBlank() ? null : unit.trim();
        this.target = target;
        this.weight = weight;
        this.direction = direction == null ? Direction.HIGHER_IS_BETTER : direction;
        if (status != null) this.status = status;
    }

    public void recordActual(BigDecimal value) {
        this.actual = value;
    }

    /** Achievement ratio in [0, 1.5], 4 decimals. */
    public BigDecimal achievement() {
        BigDecimal a;
        if (direction == Direction.LOWER_IS_BETTER) {
            a = actual.signum() == 0 ? MAX_ACHIEVEMENT : target.divide(actual, 4, RoundingMode.HALF_UP);
        } else {
            a = actual.divide(target, 4, RoundingMode.HALF_UP);
        }
        return a.min(MAX_ACHIEVEMENT).max(BigDecimal.ZERO);
    }

    public boolean counts() {
        return status == Status.ACTIVE || status == Status.COMPLETED;
    }

    /** Weighted score 0..150 over goals that count (active/completed); null if none. */
    public static BigDecimal score(Collection<KpiGoal> goals) {
        BigDecimal weights = BigDecimal.ZERO;
        BigDecimal sum = BigDecimal.ZERO;
        for (KpiGoal g : goals) {
            if (!g.counts()) continue;
            weights = weights.add(g.weight);
            sum = sum.add(g.weight.multiply(g.achievement()));
        }
        if (weights.signum() == 0) return null;
        return sum.multiply(BigDecimal.valueOf(100)).divide(weights, 1, RoundingMode.HALF_UP);
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getEmployeeId() { return employeeId; }
    public String getPeriod() { return period; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getUnit() { return unit; }
    public BigDecimal getTarget() { return target; }
    public BigDecimal getActual() { return actual; }
    public BigDecimal getWeight() { return weight; }
    public Direction getDirection() { return direction; }
    public Status getStatus() { return status; }
}
