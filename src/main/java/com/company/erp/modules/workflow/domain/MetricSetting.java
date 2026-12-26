package com.company.erp.modules.workflow.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** Target and status a company gave a metric. */
@Entity
@Table(name = "wf_metrics")
public class MetricSetting extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "metric", nullable = false, updatable = false, length = 10)
    private Metric metric;

    @Column(name = "target", precision = 12, scale = 4)
    private BigDecimal target;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private MetricStatus status;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "approved_at")
    private Instant approvedAt;

    protected MetricSetting() {
    }

    /** As in the company's sheet. */
    public MetricSetting(UUID companyId, Metric metric) {
        this.companyId = companyId;
        this.metric = metric;
        this.target = metric.trialTarget();
        this.status = metric.trialStatus();
    }

    public void target(BigDecimal value) {
        this.target = value;
    }

    public void status(MetricStatus next) {
        this.status = next;
        this.approvedBy = null;
        this.approvedAt = null;
    }

    public void approve(UUID by, Instant at) {
        this.status = MetricStatus.APPROVED;
        this.approvedBy = by;
        this.approvedAt = at;
    }

    public Metric getMetric() { return metric; }
    public BigDecimal getTarget() { return target; }
    public MetricStatus getStatus() { return status; }
    public UUID getApprovedBy() { return approvedBy; }
    public Instant getApprovedAt() { return approvedAt; }
}
