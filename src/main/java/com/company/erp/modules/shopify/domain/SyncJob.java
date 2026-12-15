package com.company.erp.modules.shopify.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import org.hibernate.annotations.ColumnTransformer;

import com.company.erp.shared.persistence.BaseEntity;

/** Durable background job (DB queue). Claimed with FOR UPDATE SKIP LOCKED, retried with exponential backoff. */
@Entity
@Table(name = "sync_jobs")
public class SyncJob extends BaseEntity {

    /** FULFILL: push a recorded shipment ({@code referenceId} = fulfillment id) to the store. */
    public enum Type { FULL_SYNC, INCREMENTAL_SYNC, REGISTER_WEBHOOKS, WEBHOOK, FULFILL }

    public enum Status { QUEUED, RUNNING, SUCCEEDED, FAILED, CANCELLED }

    public enum Trigger { CONNECT, SCHEDULE, MANUAL, WEBHOOK, RETRY }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30, updatable = false)
    private Type type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.QUEUED;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Trigger trigger;

    @Column(name = "webhook_event_id")
    private UUID webhookEventId;

    @Column(name = "reference_id", updatable = false)
    private UUID referenceId;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts;

    @Column(name = "run_after", nullable = false)
    private Instant runAfter;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "last_error", length = 2000)
    private String lastError;

    @Column(nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String stats = "{}";

    @Column(name = "requested_by")
    private UUID requestedBy;

    protected SyncJob() {
    }

    public SyncJob(UUID companyId, UUID storeId, Type type, Trigger trigger, UUID webhookEventId, UUID requestedBy, int maxAttempts,
            Instant runAfter) {
        this.companyId = companyId;
        this.storeId = storeId;
        this.type = type;
        this.trigger = trigger;
        this.webhookEventId = webhookEventId;
        this.requestedBy = requestedBy;
        this.maxAttempts = maxAttempts;
        this.runAfter = runAfter;
    }

    public void succeeded(Instant at, String statsJson) {
        this.status = Status.SUCCEEDED;
        this.finishedAt = at;
        this.lockedUntil = null;
        this.lastError = null;
        this.stats = statsJson;
    }

    /** Returns true if the job will be retried. */
    public boolean failed(Instant at, String error, boolean retryable, Instant retryAt, String statsJson) {
        this.lastError = error == null ? "error" : error.length() > 2000 ? error.substring(0, 2000) : error;
        this.lockedUntil = null;
        this.stats = statsJson;
        if (retryable && attempts < maxAttempts) {
            this.status = Status.QUEUED;
            this.runAfter = retryAt;
            return true;
        }
        this.status = Status.FAILED;
        this.finishedAt = at;
        return false;
    }

    public void retry(Instant now, UUID by) {
        this.status = Status.QUEUED;
        this.attempts = 0;
        this.runAfter = now;
        this.finishedAt = null;
        this.trigger = Trigger.RETRY;
        this.requestedBy = by;
    }

    public void cancel(Instant at, String reason) {
        this.status = Status.CANCELLED;
        this.finishedAt = at;
        this.lastError = reason;
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getStoreId() { return storeId; }
    public Type getType() { return type; }
    public Status getStatus() { return status; }
    public Trigger getTrigger() { return trigger; }
    public UUID getWebhookEventId() { return webhookEventId; }
    public UUID getReferenceId() { return referenceId; }

    public SyncJob withReference(UUID referenceId) {
        this.referenceId = referenceId;
        return this;
    }
    public int getAttempts() { return attempts; }
    public int getMaxAttempts() { return maxAttempts; }
    public Instant getRunAfter() { return runAfter; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public String getLastError() { return lastError; }
    public String getStats() { return stats; }
    public UUID getRequestedBy() { return requestedBy; }
}
