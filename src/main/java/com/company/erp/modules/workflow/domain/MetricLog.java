package com.company.erp.modules.workflow.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** Value of a metric for one person and week, typed in with its source. */
@Entity
@Table(name = "wf_metric_logs")
public class MetricLog extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "metric", nullable = false, updatable = false, length = 10)
    private Metric metric;

    @Column(name = "week_start", nullable = false, updatable = false)
    private LocalDate weekStart;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "value", nullable = false, precision = 14, scale = 4)
    private BigDecimal value;

    @Column(name = "sample", nullable = false)
    private int sample;

    @Column(name = "source_ref", nullable = false, length = 300)
    private String sourceRef;

    @Column(name = "note", length = 1000)
    private String note;

    @Column(name = "recorded_by", nullable = false)
    private UUID recordedBy;

    protected MetricLog() {
    }

    public MetricLog(UUID companyId, Metric metric, LocalDate weekStart, UUID userId) {
        this.companyId = companyId;
        this.metric = metric;
        this.weekStart = weekStart;
        this.userId = userId;
    }

    public void record(BigDecimal value, int sample, String sourceRef, String note, UUID by) {
        this.value = value;
        this.sample = sample;
        this.sourceRef = sourceRef.trim();
        this.note = note == null || note.isBlank() ? null : note.trim();
        this.recordedBy = by;
    }

    public Metric getMetric() { return metric; }
    public LocalDate getWeekStart() { return weekStart; }
    public UUID getUserId() { return userId; }
    public BigDecimal getValue() { return value; }
    public int getSample() { return sample; }
    public String getSourceRef() { return sourceRef; }
    public String getNote() { return note; }
    public UUID getRecordedBy() { return recordedBy; }
}
