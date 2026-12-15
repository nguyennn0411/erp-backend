package com.company.erp.modules.shopify.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.company.erp.modules.shopify.application.ShopifyClient.ShopifyApiException;
import com.company.erp.modules.shopify.domain.ShopifyConnection;
import com.company.erp.modules.shopify.domain.SyncJob;
import com.company.erp.modules.shopify.repository.ShopifyConnectionRepository;
import com.company.erp.modules.shopify.repository.SyncJobRepository;
import com.company.erp.modules.stores.StoreDirectory;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.security.CurrentUser;

import tools.jackson.databind.json.JsonMapper;

/**
 * Durable job queue on PostgreSQL. Enqueue is idempotent for sync jobs (one pending per store and type),
 * workers claim jobs with {@code FOR UPDATE SKIP LOCKED} (safe with several API instances), failures are
 * retried with exponential backoff up to {@code maxAttempts}, and jobs of a dead worker are re-queued.
 */
@Service
public class SyncJobService {

    private static final Logger log = LoggerFactory.getLogger(SyncJobService.class);
    static final Duration LOCK = Duration.ofMinutes(30);

    private final SyncJobRepository jobs;
    private final ShopifyConnectionRepository connections;
    private final ShopifySync sync;
    private final WebhookProcessor webhooks;
    private final StoreDirectory stores;
    private final ShopifyProperties properties;
    private final AuditPublisher audit;
    private final JsonMapper json;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final ObjectProvider<ShopifyFulfillmentPusher> pusher;

    public SyncJobService(SyncJobRepository jobs, ShopifyConnectionRepository connections, ShopifySync sync,
            WebhookProcessor webhooks, StoreDirectory stores, ShopifyProperties properties, AuditPublisher audit, JsonMapper json,
            Clock clock, TransactionTemplate tx, ObjectProvider<ShopifyFulfillmentPusher> pusher) {
        this.pusher = pusher;
        this.jobs = jobs;
        this.connections = connections;
        this.sync = sync;
        this.webhooks = webhooks;
        this.stores = stores;
        this.properties = properties;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
        this.tx = tx;
    }

    /** Enqueues (or returns the already pending) job. Runs in its own transaction to survive unique conflicts. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public SyncJob enqueue(UUID companyId, UUID storeId, SyncJob.Type type, SyncJob.Trigger trigger, UUID webhookEventId,
            UUID requestedBy) {
        if (type != SyncJob.Type.WEBHOOK) {
            var pending = jobs.findPending(storeId, type);
            if (pending.isPresent()) return pending.get();
        }
        try {
            return jobs.saveAndFlush(new SyncJob(companyId, storeId, type, trigger, webhookEventId, requestedBy,
                    properties.maxJobAttempts(), clock.instant()));
        } catch (DataIntegrityViolationException e) {
            return jobs.findPending(storeId, type).orElseThrow(() -> e);
        }
    }

    /** Enqueue inside the caller's transaction (used where the store row is not committed yet, e.g. OAuth callback). */
    @Transactional(propagation = Propagation.MANDATORY)
    public SyncJob enqueueInTransaction(UUID companyId, UUID storeId, SyncJob.Type type, SyncJob.Trigger trigger, UUID requestedBy) {
        return jobs.findPending(storeId, type).orElseGet(() -> jobs.save(new SyncJob(companyId, storeId, type, trigger, null,
                requestedBy, properties.maxJobAttempts(), clock.instant())));
    }

    /** One FULFILL job per shipment, in the caller's transaction (enqueued atomically with the shipment). */
    @Transactional(propagation = Propagation.MANDATORY)
    public SyncJob enqueueFulfillment(UUID companyId, UUID storeId, UUID fulfillmentId) {
        return jobs.save(new SyncJob(companyId, storeId, SyncJob.Type.FULFILL, SyncJob.Trigger.MANUAL, null, CurrentUser.find()
                .map(u -> u.id()).orElse(null), properties.maxJobAttempts(), clock.instant()).withReference(fulfillmentId));
    }

    /** Worker loop entry: claims and runs up to {@code limit} due jobs. Returns how many ran. */
    public int runDue(int limit) {
        Instant now = clock.instant();
        tx.executeWithoutResult(s -> jobs.requeueStale(now));
        List<UUID> claimed = tx.execute(s -> {
            List<UUID> ids = jobs.lockDue(now, limit);
            ids.forEach(id -> jobs.markRunning(id, now, now.plus(LOCK)));
            return ids;
        });
        if (claimed == null) return 0;
        claimed.forEach(this::execute);
        return claimed.size();
    }

    @Scheduled(fixedDelayString = "${erp.shopify.worker-delay-ms:3000}", initialDelayString = "${erp.shopify.worker-initial-delay-ms:15000}")
    void worker() {
        if (!properties.jobsEnabled()) return;
        try {
            while (runDue(5) > 0) {
                // drain the queue
            }
        } catch (RuntimeException e) {
            log.warn("Job worker iteration failed: {}", e.getClass().getSimpleName());
        }
    }

    /** Schedules incremental syncs for connected stores whose interval elapsed. */
    @Scheduled(fixedDelayString = "${erp.shopify.scheduler-delay-ms:60000}", initialDelayString = "${erp.shopify.scheduler-initial-delay-ms:30000}")
    void scheduler() {
        if (!properties.jobsEnabled()) return;
        scheduleIncremental();
    }

    public int scheduleIncremental() {
        Instant now = clock.instant();
        int n = 0;
        for (StoreDirectory.StoreInfo s : stores.syncCandidates()) {
            if (s.lastSyncedAt() == null || s.lastSyncedAt().plus(Duration.ofMinutes(s.syncIntervalMinutes())).isBefore(now)) {
                enqueue(s.companyId(), s.id(), SyncJob.Type.INCREMENTAL_SYNC, SyncJob.Trigger.SCHEDULE, null, null);
                n++;
            }
        }
        return n;
    }

    void execute(UUID jobId) {
        SyncJob job = jobs.findById(jobId).orElse(null);
        if (job == null) return;
        Map<String, Object> stats = Map.of();
        try {
            ShopifyConnection c = connections.findByCompanyIdAndStoreId(job.getCompanyId(), job.getStoreId()).orElse(null);
            stats = switch (job.getType()) {
                case FULL_SYNC, INCREMENTAL_SYNC -> {
                    if (c == null || !c.hasToken()) throw new ShopifyApiException("AUTH", false, "Store is not connected");
                    Map<String, Object> r = sync.sync(c.getId(), job.getType() == SyncJob.Type.FULL_SYNC);
                    stores.syncFinished(job.getCompanyId(), job.getStoreId(), clock.instant(), null);
                    yield r;
                }
                case REGISTER_WEBHOOKS -> {
                    if (c == null || !c.hasToken()) throw new ShopifyApiException("AUTH", false, "Store is not connected");
                    yield sync.registerWebhooks(c.getId(), properties.webhookBaseUrl().replaceAll("/$", "") + "/api/v1/shopify/webhooks");
                }
                case WEBHOOK -> webhooks.process(job.getWebhookEventId());
                case FULFILL -> pusher.getObject().push(job);
            };
            Map<String, Object> finalStats = stats;
            tx.executeWithoutResult(s -> {
                SyncJob j = jobs.findById(jobId).orElseThrow();
                j.succeeded(clock.instant(), json.writeValueAsString(finalStats));
                jobs.save(j);
            });
        } catch (RuntimeException e) {
            boolean retryable = !(e instanceof ShopifyApiException se) || se.retryable();
            String code = e instanceof ShopifyApiException se ? se.code() : e.getClass().getSimpleName();
            String message = code + ": " + failureDetail(e);
            Map<String, Object> finalStats = stats;
            boolean[] willRetry = {false};
            tx.executeWithoutResult(s -> {
                SyncJob j = jobs.findById(jobId).orElseThrow();
                Instant retryAt = clock.instant().plus(backoff(j.getAttempts()));
                willRetry[0] = j.failed(clock.instant(), message, retryable, retryAt, json.writeValueAsString(finalStats));
                jobs.save(j);
            });
            if (job.getType() == SyncJob.Type.FULFILL && !willRetry[0]) {
                pusher.getObject().failed(job, message);
            }
            if (job.getType() != SyncJob.Type.WEBHOOK && job.getType() != SyncJob.Type.FULFILL) {
                boolean auth = e instanceof ShopifyApiException se && ("AUTH".equals(se.code()) || "INVALID_REFRESH".equals(se.code()));
                stores.syncFinished(job.getCompanyId(), job.getStoreId(), clock.instant(), (auth ? "AUTH " : "") + message);
            }
            if (!willRetry[0]) {
                audit.recordFor(job.getCompanyId(), "shopify.job_failed", "sync_job", job.getId(), "Sync job failed: " + job.getType(),
                        Map.of("storeId", job.getStoreId().toString(), "error", code));
            }
            log.info("Job {} ({}) failed with {} (retry: {})", jobId, job.getType(), code, willRetry[0]);
        }
    }

    /** 30s, 1m, 2m, 4m … capped at 30 minutes. */
    /**
     * Short, data-free failure text for the job history: Shopify errors keep their own message; anything else
     * (e.g. a JDBC batch failure, whose message embeds the full INSERT with customer/product data) is reduced
     * to the first line of its root cause.
     */
    static String failureDetail(RuntimeException e) {
        if (e instanceof ShopifyApiException) return e.getMessage() == null ? "" : e.getMessage();
        Throwable root = NestedExceptionUtils.getMostSpecificCause(e);
        String text = root.getMessage() == null ? root.getClass().getSimpleName() : root.getMessage();
        text = text.lines().findFirst().orElse("").strip();
        int batchHint = text.indexOf("  Call getNextException");
        if (batchHint > 0) text = text.substring(0, batchHint);
        return text.length() > 300 ? text.substring(0, 300) : text;
    }

    static Duration backoff(int attempts) {
        long seconds = 30L << Math.max(0, Math.min(attempts - 1, 6));
        return Duration.ofSeconds(Math.min(seconds, 1800));
    }
}
