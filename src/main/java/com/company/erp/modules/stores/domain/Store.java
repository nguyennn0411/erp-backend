package com.company.erp.modules.stores.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** A sales channel of the company (Phase 3: Shopify shops). */
@Entity
@Table(name = "stores")
public class Store extends BaseEntity {

    public enum Status { ACTIVE, INACTIVE }

    public enum ConnectionStatus { NOT_CONNECTED, CONNECTED, DISCONNECTED, ERROR }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 50)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(nullable = false, length = 20)
    private String platform = "SHOPIFY";

    @Column(name = "shop_domain", length = 255)
    private String shopDomain;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Enumerated(EnumType.STRING)
    @Column(name = "connection_status", nullable = false, length = 20)
    private ConnectionStatus connectionStatus = ConnectionStatus.NOT_CONNECTED;

    @Column(length = 3)
    private String currency;

    @Column(length = 64)
    private String timezone;

    @Column(name = "sync_enabled", nullable = false)
    private boolean syncEnabled = true;

    @Column(name = "sync_interval_minutes", nullable = false)
    private int syncIntervalMinutes = 15;

    /** Target days from order to shipment (due date on the fulfillment board). */
    @Column(name = "handling_days", nullable = false)
    private int handlingDays = 3;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @Column(name = "last_error", length = 1000)
    private String lastError;

    protected Store() {
    }

    public Store(UUID companyId, String code, String name) {
        this.companyId = companyId;
        this.code = code.trim().toUpperCase();
        this.name = name.trim();
    }

    public void configure(String code, String name, Status status, boolean syncEnabled, int syncIntervalMinutes) {
        this.code = code.trim().toUpperCase();
        this.name = name.trim();
        if (status != null) this.status = status;
        this.syncEnabled = syncEnabled;
        this.syncIntervalMinutes = syncIntervalMinutes;
    }

    public void setHandlingDays(int handlingDays) {
        this.handlingDays = handlingDays;
    }

    public void connected(String shopDomain, String currency, String timezone) {
        this.shopDomain = shopDomain;
        this.connectionStatus = ConnectionStatus.CONNECTED;
        if (currency != null) this.currency = currency;
        if (timezone != null) this.timezone = timezone;
        this.lastError = null;
    }

    /** Keeps the shop domain reserved only while connected; a disconnected store can be connected elsewhere. */
    public void disconnected(ConnectionStatus status, String reason) {
        this.connectionStatus = status;
        this.shopDomain = null;
        this.lastError = reason;
    }

    public void syncFinished(Instant at, String error) {
        if (error == null) this.lastSyncedAt = at;
        this.lastError = error == null ? null : error.length() > 1000 ? error.substring(0, 1000) : error;
        if (error != null && connectionStatus == ConnectionStatus.CONNECTED && error.startsWith("AUTH")) {
            this.connectionStatus = ConnectionStatus.ERROR;
        }
    }

    public UUID getCompanyId() { return companyId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getPlatform() { return platform; }
    public String getShopDomain() { return shopDomain; }
    public Status getStatus() { return status; }
    public ConnectionStatus getConnectionStatus() { return connectionStatus; }
    public String getCurrency() { return currency; }
    public String getTimezone() { return timezone; }
    public boolean isSyncEnabled() { return syncEnabled; }
    public int getSyncIntervalMinutes() { return syncIntervalMinutes; }
    public int getHandlingDays() { return handlingDays; }
    public Instant getLastSyncedAt() { return lastSyncedAt; }
    public String getLastError() { return lastError; }
}
