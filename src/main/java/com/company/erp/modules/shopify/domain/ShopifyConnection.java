package com.company.erp.modules.shopify.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** OAuth credentials of a connected shop. Tokens are AES-GCM encrypted ("v1:"), never returned by the API. */
@Entity
@Table(name = "shopify_connections")
public class ShopifyConnection extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "shop_domain", nullable = false, length = 255)
    private String shopDomain;

    @Column(nullable = false, length = 1000)
    private String scopes;

    @Column(name = "api_version", nullable = false, length = 10)
    private String apiVersion;

    @Column(name = "access_token_enc", length = 1024)
    private String accessTokenEnc;

    @Column(name = "access_token_expires_at")
    private Instant accessTokenExpiresAt;

    @Column(name = "refresh_token_enc", length = 1024)
    private String refreshTokenEnc;

    @Column(name = "refresh_token_expires_at")
    private Instant refreshTokenExpiresAt;

    @Column(name = "shop_name", length = 255)
    private String shopName;

    @Column(name = "connected_by")
    private UUID connectedBy;

    @Column(name = "connected_at", nullable = false)
    private Instant connectedAt;

    @Column(name = "products_synced_at")
    private Instant productsSyncedAt;

    @Column(name = "customers_synced_at")
    private Instant customersSyncedAt;

    @Column(name = "orders_synced_at")
    private Instant ordersSyncedAt;

    protected ShopifyConnection() {
    }

    public ShopifyConnection(UUID companyId, UUID storeId, String shopDomain) {
        this.companyId = companyId;
        this.storeId = storeId;
        this.shopDomain = shopDomain;
    }

    public void connect(String scopes, String apiVersion, UUID by, Instant at) {
        this.scopes = scopes == null ? "" : scopes;
        this.apiVersion = apiVersion;
        this.connectedBy = by;
        this.connectedAt = at;
        this.productsSyncedAt = null;
        this.customersSyncedAt = null;
        this.ordersSyncedAt = null;
    }

    public void tokens(String accessTokenEnc, Instant accessExpiresAt, String refreshTokenEnc, Instant refreshExpiresAt) {
        this.accessTokenEnc = accessTokenEnc;
        this.accessTokenExpiresAt = accessExpiresAt;
        this.refreshTokenEnc = refreshTokenEnc;
        this.refreshTokenExpiresAt = refreshExpiresAt;
    }

    /** Credential revocation / uninstall: tokens are erased, the row is kept for later compliance webhooks. */
    public void wipeTokens() {
        tokens(null, null, null, null);
    }

    public boolean hasToken() {
        return accessTokenEnc != null;
    }

    public void shopInfo(String name) {
        this.shopName = name;
    }

    public void synced(Instant products, Instant customers, Instant orders) {
        if (products != null) this.productsSyncedAt = products;
        if (customers != null) this.customersSyncedAt = customers;
        if (orders != null) this.ordersSyncedAt = orders;
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getStoreId() { return storeId; }
    public String getShopDomain() { return shopDomain; }
    public String getScopes() { return scopes; }
    public String getApiVersion() { return apiVersion; }
    public String getAccessTokenEnc() { return accessTokenEnc; }
    public Instant getAccessTokenExpiresAt() { return accessTokenExpiresAt; }
    public String getRefreshTokenEnc() { return refreshTokenEnc; }
    public Instant getRefreshTokenExpiresAt() { return refreshTokenExpiresAt; }
    public String getShopName() { return shopName; }
    public Instant getConnectedAt() { return connectedAt; }
    public Instant getProductsSyncedAt() { return productsSyncedAt; }
    public Instant getCustomersSyncedAt() { return customersSyncedAt; }
    public Instant getOrdersSyncedAt() { return ordersSyncedAt; }
}
