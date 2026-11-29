package com.company.erp.modules.shopify.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.ColumnTransformer;

/** A received webhook delivery; {@code webhookId} (X-Shopify-Webhook-Id) is unique = idempotency key. */
@Entity
@Table(name = "shopify_webhook_events")
public class WebhookEvent {

    public enum Status { RECEIVED, PROCESSED, IGNORED, FAILED }

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "webhook_id", nullable = false, unique = true, length = 100)
    private String webhookId;

    @Column(name = "event_id", length = 100)
    private String eventId;

    @Column(nullable = false, length = 100)
    private String topic;

    @Column(name = "shop_domain", nullable = false, length = 255)
    private String shopDomain;

    @Column(name = "company_id")
    private UUID companyId;

    @Column(name = "store_id")
    private UUID storeId;

    @Column(name = "api_version", length = 20)
    private String apiVersion;

    @Column(name = "resource_gid", length = 255)
    private String resourceGid;

    @Column(columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String payload;

    @Column(name = "triggered_at")
    private Instant triggeredAt;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.RECEIVED;

    protected WebhookEvent() {
    }

    public WebhookEvent(String webhookId, String eventId, String topic, String shopDomain, String apiVersion, Instant triggeredAt,
            Instant receivedAt) {
        this.webhookId = webhookId;
        this.eventId = eventId;
        this.topic = topic;
        this.shopDomain = shopDomain;
        this.apiVersion = apiVersion;
        this.triggeredAt = triggeredAt;
        this.receivedAt = receivedAt;
    }

    public void attach(UUID companyId, UUID storeId, String resourceGid, String payload) {
        this.companyId = companyId;
        this.storeId = storeId;
        this.resourceGid = resourceGid;
        this.payload = payload;
    }

    public void finish(Status status, Instant at) {
        this.status = status;
        this.processedAt = at;
        this.payload = null; // do not retain personal data from payloads
    }

    public UUID getId() { return id; }
    public String getWebhookId() { return webhookId; }
    public String getEventId() { return eventId; }
    public String getTopic() { return topic; }
    public String getShopDomain() { return shopDomain; }
    public UUID getCompanyId() { return companyId; }
    public UUID getStoreId() { return storeId; }
    public String getResourceGid() { return resourceGid; }
    public String getPayload() { return payload; }
    public Instant getTriggeredAt() { return triggeredAt; }
    public Instant getReceivedAt() { return receivedAt; }
    public Instant getProcessedAt() { return processedAt; }
    public Status getStatus() { return status; }
}
