package com.company.erp.modules.shopify.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.shopify.application.ShopifyClient.ShopifyApiException;
import com.company.erp.modules.shopify.application.ShopifyClient.TokenResponse;
import com.company.erp.modules.shopify.domain.ShopifyConnection;
import com.company.erp.modules.shopify.repository.ShopifyConnectionRepository;
import com.company.erp.shared.security.SecretEncryptor;

/**
 * Expiring offline tokens: the access token lives ~1h, the refresh token ~90 days and rotates on every refresh.
 * Refresh runs under a row lock so two workers never rotate the same store's token pair concurrently, and the
 * new pair is persisted before it is used.
 */
@Service
public class TokenService {

    static final Duration REFRESH_MARGIN = Duration.ofSeconds(60);

    private final ShopifyConnectionRepository connections;
    private final ShopifyClient client;
    private final SecretEncryptor encryptor;
    private final Clock clock;

    public TokenService(ShopifyConnectionRepository connections, ShopifyClient client, SecretEncryptor encryptor, Clock clock) {
        this.connections = connections;
        this.client = client;
        this.encryptor = encryptor;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String accessToken(UUID connectionId, boolean forceRefresh) {
        ShopifyConnection c = connections.lockById(connectionId)
                .orElseThrow(() -> new ShopifyApiException("AUTH", false, "Store is not connected"));
        if (!c.hasToken()) throw new ShopifyApiException("AUTH", false, "Store is not connected");
        Instant now = clock.instant();
        boolean expiring = c.getAccessTokenExpiresAt() != null;
        if (!forceRefresh && (!expiring || c.getAccessTokenExpiresAt().isAfter(now.plus(REFRESH_MARGIN)))) {
            return encryptor.decrypt(c.getAccessTokenEnc());
        }
        if (c.getRefreshTokenEnc() == null
                || (c.getRefreshTokenExpiresAt() != null && !c.getRefreshTokenExpiresAt().isAfter(now))) {
            throw new ShopifyApiException("INVALID_REFRESH", false, "Refresh token expired: reconnect the store");
        }
        TokenResponse t = client.refresh(c.getShopDomain(), encryptor.decrypt(c.getRefreshTokenEnc()));
        apply(c, t, now);
        connections.saveAndFlush(c);
        return t.accessToken();
    }

    /** Stores a token response on the connection (encrypted). Non-expiring tokens have no expiry fields. */
    public void apply(ShopifyConnection c, TokenResponse t, Instant now) {
        c.tokens(encryptor.encrypt(t.accessToken()),
                t.expiresIn() == null ? null : now.plusSeconds(t.expiresIn()),
                t.refreshToken() == null ? null : encryptor.encrypt(t.refreshToken()),
                t.refreshTokenExpiresIn() == null ? null : now.plusSeconds(t.refreshTokenExpiresIn()));
    }
}
