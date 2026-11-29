package com.company.erp.modules.shopify.application;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.shopify.application.ShopifyClient.ShopifyApiException;
import com.company.erp.modules.shopify.application.ShopifyClient.TokenResponse;
import com.company.erp.modules.shopify.domain.OAuthState;
import com.company.erp.modules.shopify.domain.ShopifyConnection;
import com.company.erp.modules.shopify.domain.SyncJob;
import com.company.erp.modules.shopify.repository.OAuthStateRepository;
import com.company.erp.modules.shopify.repository.ShopifyConnectionRepository;
import com.company.erp.modules.stores.StoreDirectory;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.ScopeType;

/**
 * OAuth authorization code grant for connecting a shop. Checks on the callback, in order: state (single use,
 * not expired, issued to the same signed-in user), HMAC (hex, client secret), shop domain (anchored regex and equal
 * to the shop the state was issued for), timestamp freshness (replay window); then the code is exchanged for an
 * EXPIRING offline token (+ rotating refresh token), stored encrypted, and the initial full sync is queued.
 */
@Service
public class OAuthService {

    static final Duration CALLBACK_MAX_AGE = Duration.ofMinutes(10);

    public record StartResult(String authorizeUrl, Instant expiresAt) {
    }

    /** Where the browser is sent after the callback (relative to the web app). */
    public record CallbackResult(UUID storeId, String errorCode) {
    }

    private final ShopifyProperties properties;
    private final OAuthStateRepository states;
    private final ShopifyConnectionRepository connections;
    private final ShopifyClient client;
    private final TokenService tokens;
    private final ShopifySync sync;
    private final SyncJobService jobs;
    private final StoreDirectory stores;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public OAuthService(ShopifyProperties properties, OAuthStateRepository states, ShopifyConnectionRepository connections,
            ShopifyClient client, TokenService tokens, ShopifySync sync, SyncJobService jobs, StoreDirectory stores,
            AccessControl access, AuditPublisher audit, Clock clock) {
        this.properties = properties;
        this.states = states;
        this.connections = connections;
        this.client = client;
        this.tokens = tokens;
        this.sync = sync;
        this.jobs = jobs;
        this.stores = stores;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public StartResult start(String shopInput, UUID storeId, String storeName) {
        requireConfigured();
        UUID companyId = access.requireCompanyId();
        if (storeId == null) access.require("store:manage");
        else {
            access.require("store:manage", ScopeType.STORE, storeId);
            stores.find(companyId, storeId).orElseThrow(() -> ErpException.notFound("store"));
        }
        String shop = ShopifySignatures.normaliseShop(shopInput);
        if (!ShopifySignatures.validShopDomain(shop)) {
            throw ErpException.badRequest("INVALID_SHOP_DOMAIN", "Use the shop's myshopify.com domain (e.g. my-shop.myshopify.com)");
        }
        stores.findByShopDomain(shop).filter(s -> !s.id().equals(storeId)).ifPresent(s -> {
            throw ErpException.conflict("SHOP_ALREADY_CONNECTED", "This Shopify shop is already connected to a store");
        });
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String state = HexFormat.of().formatHex(raw);
        Instant now = clock.instant();
        Instant expires = now.plus(Duration.ofMinutes(properties.stateTtlMinutes()));
        states.save(new OAuthState(ShopifySignatures.sha256Hex(state), companyId, CurrentUser.id(), storeId, shop,
                storeName == null || storeName.isBlank() ? null : storeName.trim(), now, expires));
        String url = "https://" + shop + "/admin/oauth/authorize?client_id=" + enc(properties.clientId())
                + "&scope=" + enc(properties.scopes()) + "&redirect_uri=" + enc(properties.redirectUri()) + "&state=" + state;
        audit.record("shopify.oauth_started", "store", storeId, "Started Shopify connection for " + shop, Map.of("shop", shop));
        return new StartResult(url, expires);
    }

    /** Never throws for expected failures: returns an error code shown by the web app. */
    @Transactional(noRollbackFor = ErpException.class)
    public CallbackResult callback(Map<String, String> params) {
        if (!properties.configured()) return new CallbackResult(null, "SHOPIFY_NOT_CONFIGURED");
        String state = params.get("state");
        if (state == null || state.isBlank()) return new CallbackResult(null, "OAUTH_STATE_INVALID");
        OAuthState st = states.lockByHash(ShopifySignatures.sha256Hex(state)).orElse(null);
        Instant now = clock.instant();
        if (st == null || st.getUsedAt() != null || st.getExpiresAt().isBefore(now)) {
            return new CallbackResult(null, "OAUTH_STATE_INVALID");
        }
        st.use(now); // single use, even if the remaining checks fail
        states.save(st);
        if (!st.getUserId().equals(CurrentUser.id())) return new CallbackResult(null, "OAUTH_STATE_INVALID");
        if (!ShopifySignatures.verifyCallback(params, properties.clientSecret())) return new CallbackResult(null, "OAUTH_HMAC_INVALID");
        String shop = params.get("shop");
        if (!ShopifySignatures.validShopDomain(shop) || !shop.equalsIgnoreCase(st.getShopDomain())) {
            return new CallbackResult(null, "INVALID_SHOP_DOMAIN");
        }
        try {
            long ts = Long.parseLong(params.getOrDefault("timestamp", "0"));
            if (Math.abs(now.getEpochSecond() - ts) > CALLBACK_MAX_AGE.toSeconds()) return new CallbackResult(null, "OAUTH_EXPIRED");
        } catch (NumberFormatException e) {
            return new CallbackResult(null, "OAUTH_EXPIRED");
        }
        TokenResponse token;
        try {
            token = client.exchangeCode(shop, params.get("code"));
        } catch (ShopifyApiException e) {
            return new CallbackResult(st.getStoreId(), "OAUTH_EXCHANGE_FAILED");
        }
        if (token.accessToken() == null) return new CallbackResult(st.getStoreId(), "OAUTH_EXCHANGE_FAILED");

        UUID companyId = st.getCompanyId();
        UUID storeId = st.getStoreId() != null ? st.getStoreId()
                : stores.create(companyId, st.getStoreName() != null ? st.getStoreName() : shop.replace(".myshopify.com", ""));
        ShopifyConnection c = connections.findByCompanyIdAndStoreId(companyId, storeId).orElse(null);
        if (c != null && !c.getShopDomain().equalsIgnoreCase(shop)) {
            connections.delete(c);
            connections.flush();
            c = null;
        }
        if (c == null) c = new ShopifyConnection(companyId, storeId, shop.toLowerCase());
        c.connect(token.scope(), properties.apiVersion(), st.getUserId(), now);
        tokens.apply(c, token, now);
        connections.saveAndFlush(c);

        String currency = null;
        String timezone = null;
        try {
            var shopInfo = client.graphql(shop, token.accessToken(), ShopifyQueries.SHOP, Map.of()).path("shop");
            currency = shopInfo.path("currencyCode").asString(null);
            timezone = shopInfo.path("ianaTimezone").asString(null);
            c.shopInfo(shopInfo.path("name").asString(null));
            connections.save(c);
        } catch (ShopifyApiException e) {
            // shop details are refreshed later; the connection itself is valid
        }
        stores.markConnected(companyId, storeId, shop, currency, timezone);
        jobs.enqueueInTransaction(companyId, storeId, SyncJob.Type.FULL_SYNC, SyncJob.Trigger.CONNECT, st.getUserId());
        if (properties.webhooksEnabled()) {
            jobs.enqueueInTransaction(companyId, storeId, SyncJob.Type.REGISTER_WEBHOOKS, SyncJob.Trigger.CONNECT, st.getUserId());
        }
        audit.recordFor(companyId, "shopify.connected", "store", storeId, "Connected Shopify shop " + shop,
                Map.of("shop", shop, "scopes", token.scope() == null ? "" : token.scope(), "expiringToken", token.expiresIn() != null));
        return new CallbackResult(storeId, null);
    }

    private void requireConfigured() {
        if (!properties.configured()) {
            throw new ErpException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "SHOPIFY_NOT_CONFIGURED",
                    "Shopify app credentials are not configured on the server");
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
