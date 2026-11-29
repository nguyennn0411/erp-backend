package com.company.erp.modules.shopify.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Single-use OAuth state; only its SHA-256 hash is stored. */
@Entity
@Table(name = "shopify_oauth_states")
public class OAuthState {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "state_hash", nullable = false, unique = true, length = 64)
    private String stateHash;

    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "store_id")
    private UUID storeId;

    @Column(name = "shop_domain", nullable = false, length = 255)
    private String shopDomain;

    @Column(name = "store_name", length = 200)
    private String storeName;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "used_at")
    private Instant usedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected OAuthState() {
    }

    public OAuthState(String stateHash, UUID companyId, UUID userId, UUID storeId, String shopDomain, String storeName,
            Instant now, Instant expiresAt) {
        this.stateHash = stateHash;
        this.companyId = companyId;
        this.userId = userId;
        this.storeId = storeId;
        this.shopDomain = shopDomain;
        this.storeName = storeName;
        this.createdAt = now;
        this.expiresAt = expiresAt;
    }

    public void use(Instant at) {
        this.usedAt = at;
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getUserId() { return userId; }
    public UUID getStoreId() { return storeId; }
    public String getShopDomain() { return shopDomain; }
    public String getStoreName() { return storeName; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getUsedAt() { return usedAt; }
}
