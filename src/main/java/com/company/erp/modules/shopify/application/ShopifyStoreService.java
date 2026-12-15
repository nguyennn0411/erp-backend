package com.company.erp.modules.shopify.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.sales.SalesStatistics;
import com.company.erp.modules.shopify.domain.ShopifyConnection;
import com.company.erp.modules.shopify.domain.SyncJob;
import com.company.erp.modules.shopify.domain.WebhookEvent;
import com.company.erp.modules.shopify.repository.ShopifyConnectionRepository;
import com.company.erp.modules.shopify.repository.SyncJobRepository;
import com.company.erp.modules.shopify.repository.WebhookEventRepository;
import com.company.erp.modules.stores.StoreDirectory;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.ScopeType;

import tools.jackson.databind.json.JsonMapper;

/** Store-level Shopify operations for the UI: connection info, manual sync, disconnect, job history, sync dashboard. */
@Service
public class ShopifyStoreService {

    public record Status(boolean configured, String apiVersion, String scopes, boolean webhooksEnabled, boolean jobsEnabled) {
    }

    public record ConnectionView(UUID storeId, String shopDomain, String shopName, String scopes, String apiVersion,
            boolean connected, boolean expiringToken, Instant accessTokenExpiresAt, Instant refreshTokenExpiresAt,
            Instant connectedAt, Instant productsSyncedAt, Instant customersSyncedAt, Instant ordersSyncedAt, List<String> missingScopes) {
    }

    /** Configured scopes the shop has not granted yet (write_x implies read_x). Non-empty = reconnect to approve them. */
    static List<String> missingScopes(String wanted, String granted) {
        java.util.Set<String> have = new java.util.HashSet<>();
        for (String s : (granted == null ? "" : granted).split(",")) {
            String t = s.trim();
            if (t.isEmpty()) continue;
            have.add(t);
            if (t.startsWith("write_")) have.add("read_" + t.substring(6));
        }
        List<String> out = new java.util.ArrayList<>();
        for (String s : wanted.split(",")) {
            String t = s.trim();
            if (!t.isEmpty() && !have.contains(t)) out.add(t);
        }
        return out;
    }

    public record JobView(UUID id, String type, String status, String trigger, int attempts, int maxAttempts, Instant runAfter,
            Instant startedAt, Instant finishedAt, String lastError, Map<String, Object> stats, Instant createdAt) {
    }

    public record EventView(UUID id, String topic, String status, String resourceGid, Instant triggeredAt, Instant receivedAt,
            Instant processedAt) {
    }

    public record StoreSyncRow(UUID storeId, String storeName, String connectionStatus, Instant lastSyncedAt, boolean syncEnabled,
            Map<String, Long> jobsLast24h, String currency, long orders30d, BigDecimal revenue30d, BigDecimal averageOrderValue30d,
            double refundRate30d) {
    }

    public record Dashboard(List<StoreSyncRow> stores, List<JobView> recentFailures, Instant generatedAt) {
    }

    private final ShopifyConnectionRepository connections;
    private final SyncJobRepository jobs;
    private final WebhookEventRepository events;
    private final SyncJobService jobService;
    private final WebhookProcessor webhooks;
    private final ShopifyClient client;
    private final TokenService tokens;
    private final StoreDirectory stores;
    private final SalesStatistics sales;
    private final ShopifyProperties properties;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final JsonMapper json;
    private final Clock clock;

    public ShopifyStoreService(ShopifyConnectionRepository connections, SyncJobRepository jobs, WebhookEventRepository events,
            SyncJobService jobService, WebhookProcessor webhooks, ShopifyClient client, TokenService tokens, StoreDirectory stores,
            SalesStatistics sales, ShopifyProperties properties, AccessControl access, AuditPublisher audit, JsonMapper json,
            Clock clock) {
        this.connections = connections;
        this.jobs = jobs;
        this.events = events;
        this.jobService = jobService;
        this.webhooks = webhooks;
        this.client = client;
        this.tokens = tokens;
        this.stores = stores;
        this.sales = sales;
        this.properties = properties;
        this.access = access;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
    }

    public Status status() {
        return new Status(properties.configured(), properties.apiVersion(), properties.scopes(), properties.webhooksEnabled(),
                properties.jobsEnabled());
    }

    @Transactional(readOnly = true)
    public ConnectionView connection(UUID storeId) {
        access.require("store:read", ScopeType.STORE, storeId);
        UUID companyId = access.requireCompanyId();
        stores.find(companyId, storeId).orElseThrow(() -> ErpException.notFound("store"));
        ShopifyConnection c = connections.findByCompanyIdAndStoreId(companyId, storeId).orElse(null);
        if (c == null) return null;
        return new ConnectionView(storeId, c.getShopDomain(), c.getShopName(), c.getScopes(), c.getApiVersion(), c.hasToken(),
                c.getAccessTokenExpiresAt() != null, c.getAccessTokenExpiresAt(), c.getRefreshTokenExpiresAt(), c.getConnectedAt(),
                c.getProductsSyncedAt(), c.getCustomersSyncedAt(), c.getOrdersSyncedAt(), missingScopes(properties.scopes(), c.getScopes()));
    }

    @Transactional
    public JobView requestSync(UUID storeId, boolean full) {
        access.require("store:update", ScopeType.STORE, storeId);
        UUID companyId = access.requireCompanyId();
        var store = stores.find(companyId, storeId).orElseThrow(() -> ErpException.notFound("store"));
        if (!store.connected()) throw ErpException.unprocessable("STORE_NOT_CONNECTED", "Connect the store to Shopify first");
        SyncJob j = jobService.enqueue(companyId, storeId, full ? SyncJob.Type.FULL_SYNC : SyncJob.Type.INCREMENTAL_SYNC,
                SyncJob.Trigger.MANUAL, null, CurrentUser.id());
        audit.record("shopify.sync_requested", "store", storeId, "Requested " + j.getType() + " for " + store.name(), Map.of());
        return view(j);
    }

    @Transactional
    public void disconnect(UUID storeId) {
        access.require("store:manage", ScopeType.STORE, storeId);
        UUID companyId = access.requireCompanyId();
        stores.find(companyId, storeId).orElseThrow(() -> ErpException.notFound("store"));
        connections.findByCompanyIdAndStoreId(companyId, storeId).filter(ShopifyConnection::hasToken).ifPresent(c -> {
            try {
                client.revoke(c.getShopDomain(), tokens.accessToken(c.getId(), false));
            } catch (RuntimeException e) {
                // best effort: local credentials are erased regardless
            }
        });
        webhooks.uninstall(companyId, storeId, "Disconnected by " + CurrentUser.require().email());
    }

    @Transactional(readOnly = true)
    public PageResponse<JobView> jobs(UUID storeId, SyncJob.Status status, Pageable pageable) {
        access.require("store:read", ScopeType.STORE, storeId);
        return PageResponse.of(jobs.search(access.requireCompanyId(), storeId, status, pageable), this::view);
    }

    @Transactional
    public JobView retry(UUID jobId) {
        SyncJob j = jobs.findByIdAndCompanyId(jobId, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("sync_job"));
        access.require("store:update", ScopeType.STORE, j.getStoreId());
        if (j.getStatus() != SyncJob.Status.FAILED && j.getStatus() != SyncJob.Status.CANCELLED) {
            throw ErpException.unprocessable("JOB_NOT_RETRYABLE", "Only failed or cancelled jobs can be retried");
        }
        if (j.getType() != SyncJob.Type.WEBHOOK && jobs.findPending(j.getStoreId(), j.getType()).isPresent()) {
            throw ErpException.conflict("JOB_ALREADY_PENDING", "A job of this type is already queued for the store");
        }
        j.retry(clock.instant(), CurrentUser.id());
        jobs.saveAndFlush(j);
        audit.record("shopify.job_retried", "sync_job", j.getId(), "Retried sync job " + j.getType(), Map.of());
        return view(j);
    }

    @Transactional(readOnly = true)
    public PageResponse<EventView> webhookEvents(UUID storeId, Pageable pageable) {
        access.require("store:read", ScopeType.STORE, storeId);
        return PageResponse.of(events.findByCompanyIdAndStoreIdOrderByReceivedAtDesc(access.requireCompanyId(), storeId, pageable),
                e -> new EventView(e.getId(), e.getTopic(), e.getStatus().name(), e.getResourceGid(), e.getTriggeredAt(),
                        e.getReceivedAt(), e.getProcessedAt()));
    }

    @Transactional(readOnly = true)
    public Dashboard dashboard() {
        UUID companyId = access.requireCompanyId();
        Set<UUID> readable = stores.readableStoreIds("store:read");
        Instant now = clock.instant();
        Map<UUID, Map<String, Long>> counts = new HashMap<>();
        jobs.countsSince(companyId, now.minus(Duration.ofHours(24)))
                .forEach(r -> counts.computeIfAbsent(r.getStoreId(), k -> new HashMap<>()).put(r.getStatus(), r.getCount()));
        Map<UUID, SalesStatistics.StoreSales> stats = new HashMap<>();
        sales.byStore(companyId, now.minus(Duration.ofDays(30)), now).forEach(s -> stats.merge(s.storeId(), s, (a, b) -> a));
        List<StoreSyncRow> rows = stores.list(companyId).stream().filter(s -> readable == null || readable.contains(s.id())).map(s -> {
            var st = stats.get(s.id());
            return new StoreSyncRow(s.id(), s.name(), s.connectionStatus(), s.lastSyncedAt(), s.syncEnabled(),
                    counts.getOrDefault(s.id(), Map.of()), st == null ? s.currency() : st.currency(), st == null ? 0 : st.orders(),
                    st == null ? BigDecimal.ZERO : st.revenue(), st == null ? BigDecimal.ZERO : st.averageOrderValue(),
                    st == null ? 0 : st.refundRate());
        }).toList();
        List<JobView> failures = jobs.recentFailures(companyId, PageRequest.of(0, 10)).stream()
                .filter(j -> readable == null || readable.contains(j.getStoreId())).map(this::view).toList();
        return new Dashboard(rows, failures, now);
    }

    @SuppressWarnings("unchecked")
    private JobView view(SyncJob j) {
        Map<String, Object> stats;
        try {
            stats = json.readValue(j.getStats() == null ? "{}" : j.getStats(), Map.class);
        } catch (RuntimeException e) {
            stats = Map.of();
        }
        return new JobView(j.getId(), j.getType().name(), j.getStatus().name(), j.getTrigger().name(), j.getAttempts(),
                j.getMaxAttempts(), j.getRunAfter(), j.getStartedAt(), j.getFinishedAt(), j.getLastError(), stats, j.getCreatedAt());
    }
}
