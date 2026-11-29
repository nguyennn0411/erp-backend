package com.company.erp.modules.shopify.application;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.company.erp.modules.customers.CustomerImport;
import com.company.erp.modules.products.ProductCatalog;
import com.company.erp.modules.sales.SalesImport;
import com.company.erp.modules.shopify.domain.ShopifyConnection;
import com.company.erp.modules.shopify.domain.SyncJob;
import com.company.erp.modules.shopify.domain.WebhookEvent;
import com.company.erp.modules.shopify.repository.ShopifyConnectionRepository;
import com.company.erp.modules.shopify.repository.SyncJobRepository;
import com.company.erp.modules.shopify.repository.WebhookEventRepository;
import com.company.erp.modules.stores.StoreDirectory;
import com.company.erp.shared.auditing.AuditPublisher;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Webhook pipeline: {@link #receive} verifies HMAC on the raw body, deduplicates by X-Shopify-Webhook-Id and
 * stores + enqueues the event (fast 200 response); {@link #process} runs later in the job worker.
 * Resource topics re-read the resource through GraphQL (current state, no reliance on payload order).
 */
@Service
public class WebhookProcessor {

    public enum Outcome { ACCEPTED, DUPLICATE, UNKNOWN_SHOP, INVALID_SIGNATURE }

    public record Delivery(String topic, String shopDomain, String hmac, String webhookId, String eventId, String apiVersion,
            String triggeredAt, byte[] body) {
    }

    private final WebhookEventRepository events;
    private final ShopifyConnectionRepository connections;
    private final SyncJobRepository jobs;
    private final ShopifySync sync;
    private final ProductCatalog catalog;
    private final CustomerImport customers;
    private final SalesImport sales;
    private final StoreDirectory stores;
    private final ShopifyProperties properties;
    private final AuditPublisher audit;
    private final JsonMapper json;
    private final Clock clock;
    private final TransactionTemplate tx;

    public WebhookProcessor(WebhookEventRepository events, ShopifyConnectionRepository connections, SyncJobRepository jobs,
            ShopifySync sync, ProductCatalog catalog, CustomerImport customers, SalesImport sales, StoreDirectory stores,
            ShopifyProperties properties, AuditPublisher audit, JsonMapper json, Clock clock, TransactionTemplate tx) {
        this.events = events;
        this.connections = connections;
        this.jobs = jobs;
        this.sync = sync;
        this.catalog = catalog;
        this.customers = customers;
        this.sales = sales;
        this.stores = stores;
        this.properties = properties;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
        this.tx = tx;
    }

    public Outcome receive(Delivery d) {
        if (!ShopifySignatures.verifyWebhook(d.body(), d.hmac(), properties.clientSecret())) {
            return Outcome.INVALID_SIGNATURE;
        }
        if (d.webhookId() == null || d.topic() == null || d.shopDomain() == null) {
            return Outcome.INVALID_SIGNATURE;
        }
        String shop = d.shopDomain().toLowerCase();
        try {
            return tx.execute(s -> {
                if (events.existsByWebhookId(d.webhookId())) return Outcome.DUPLICATE;
                WebhookEvent e = new WebhookEvent(d.webhookId(), d.eventId(), d.topic(), shop, d.apiVersion(),
                        parseInstant(d.triggeredAt()), clock.instant());
                ShopifyConnection c = connections.findByShopDomain(shop).stream().findFirst().orElse(null);
                if (c == null) {
                    e.finish(WebhookEvent.Status.IGNORED, clock.instant());
                    events.saveAndFlush(e);
                    return Outcome.UNKNOWN_SHOP;
                }
                JsonNode body = json.readTree(d.body());
                boolean compliance = d.topic().startsWith("customers/data_request") || d.topic().equals("customers/redact")
                        || d.topic().equals("shop/redact");
                // personal data is kept only for compliance actions and erased after processing
                e.attach(c.getCompanyId(), c.getStoreId(), resourceGid(d.topic(), body), compliance ? new String(d.body(),
                        java.nio.charset.StandardCharsets.UTF_8) : null);
                events.saveAndFlush(e);
                jobs.save(new SyncJob(c.getCompanyId(), c.getStoreId(), SyncJob.Type.WEBHOOK, SyncJob.Trigger.WEBHOOK, e.getId(), null,
                        properties.maxJobAttempts(), clock.instant()));
                return Outcome.ACCEPTED;
            });
        } catch (DataIntegrityViolationException race) {
            return Outcome.DUPLICATE; // concurrent redelivery of the same webhook id
        }
    }

    @Transactional
    public Map<String, Object> process(UUID eventId) {
        WebhookEvent e = events.findById(eventId).orElseThrow();
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("topic", e.getTopic());
        if (e.getStatus() == WebhookEvent.Status.PROCESSED) {
            stats.put("result", "already processed");
            return stats;
        }
        ShopifyConnection c = connections.findByCompanyIdAndStoreId(e.getCompanyId(), e.getStoreId()).orElse(null);
        String topic = e.getTopic();
        WebhookEvent.Status status = WebhookEvent.Status.PROCESSED;
        switch (topic) {
            case "products/create", "products/update", "orders/create", "orders/updated", "orders/cancelled", "orders/paid",
                    "orders/fulfilled", "customers/create", "customers/update" -> {
                if (c == null || !c.hasToken() || e.getResourceGid() == null) {
                    status = WebhookEvent.Status.IGNORED;
                } else {
                    stats.put("found", sync.refreshResource(c.getId(), e.getResourceGid()));
                }
            }
            case "products/delete" -> {
                if (e.getResourceGid() != null) catalog.markListingDeleted(e.getCompanyId(), e.getStoreId(), e.getResourceGid(), clock.instant());
            }
            case "app/uninstalled" -> {
                uninstall(e.getCompanyId(), e.getStoreId(), "App uninstalled from Shopify");
            }
            case "customers/redact" -> {
                JsonNode body = json.readTree(e.getPayload() == null ? "{}" : e.getPayload());
                String customerGid = "gid://shopify/Customer/" + body.path("customer").path("id").asString("");
                customers.redact(e.getCompanyId(), e.getStoreId(), customerGid).ifPresent(id -> {
                    stats.put("orderEmailsRedacted", sales.redactCustomerEmails(e.getCompanyId(), e.getStoreId(), id));
                });
            }
            case "customers/data_request" -> {
                JsonNode body = json.readTree(e.getPayload() == null ? "{}" : e.getPayload());
                String customerGid = "gid://shopify/Customer/" + body.path("customer").path("id").asString("");
                boolean held = customers.dataExport(e.getCompanyId(), e.getStoreId(), customerGid).isPresent();
                // the merchant must be given the data: recorded for follow-up by the store owner (no PII in the audit)
                audit.recordFor(e.getCompanyId(), "shopify.compliance.data_request", "store", e.getStoreId(),
                        "Shopify customer data request received", Map.of("dataHeld", held,
                                "dataRequestId", body.path("data_request").path("id").asString("")));
                stats.put("dataHeld", held);
            }
            case "shop/redact" -> {
                stats.put("customersRedacted", customers.redactStore(e.getCompanyId(), e.getStoreId()));
                stats.put("orderEmailsRedacted", sales.redactStoreEmails(e.getCompanyId(), e.getStoreId()));
                connections.findByCompanyIdAndStoreId(e.getCompanyId(), e.getStoreId()).ifPresent(connections::delete);
            }
            default -> status = WebhookEvent.Status.IGNORED;
        }
        WebhookEvent fresh = events.findById(eventId).orElseThrow();
        fresh.finish(status, clock.instant());
        events.save(fresh);
        stats.put("result", status.name());
        return stats;
    }

    /** Credential revocation / uninstall cleanup: erase tokens, stop jobs, mark the store disconnected. */
    @Transactional
    public void uninstall(UUID companyId, UUID storeId, String reason) {
        connections.findByCompanyIdAndStoreId(companyId, storeId).ifPresent(c -> {
            c.wipeTokens();
            connections.save(c);
        });
        jobs.cancelQueued(storeId, clock.instant(), reason);
        stores.markDisconnected(companyId, storeId, false, reason);
        audit.recordFor(companyId, "shopify.disconnected", "store", storeId, "Store disconnected: " + reason, Map.of());
    }

    /** GraphQL id of the resource: payloads carry admin_graphql_api_id; delete payloads only the numeric id. */
    static String resourceGid(String topic, JsonNode body) {
        String gid = body.path("admin_graphql_api_id").asString(null);
        if (gid != null) return gid;
        String id = body.path("id").asString(null);
        if (id == null) return null;
        if (topic.startsWith("products/")) return "gid://shopify/Product/" + id;
        if (topic.startsWith("orders/")) return "gid://shopify/Order/" + id;
        if (topic.startsWith("customers/") && !topic.contains("redact") && !topic.contains("data_request")) {
            return "gid://shopify/Customer/" + id;
        }
        return null;
    }

    private static Instant parseInstant(String s) {
        try {
            return s == null ? null : Instant.parse(s);
        } catch (RuntimeException e) {
            try {
                return java.time.OffsetDateTime.parse(s).toInstant();
            } catch (RuntimeException e2) {
                return null;
            }
        }
    }
}
