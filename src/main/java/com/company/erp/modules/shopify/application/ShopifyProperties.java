package com.company.erp.modules.shopify.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Shopify app credentials and integration settings (environment variables, never committed).
 *
 * @param clientId        app client id (ERP_SHOPIFY_CLIENT_ID)
 * @param clientSecret    app client secret (ERP_SHOPIFY_CLIENT_SECRET), also the webhook HMAC key
 * @param scopes          requested access scopes
 * @param apiVersion      pinned Admin API version (update quarterly)
 * @param redirectUri     OAuth callback URL registered in the app configuration (public HTTPS URL)
 * @param webhookBaseUrl  public HTTPS base URL for webhook subscriptions; empty = do not register webhooks
 * @param apiBaseUrl      test-only override of https://{shop} (points to a local fake Shopify)
 * @param jobsEnabled     run the background job worker and scheduler in this instance
 */
@ConfigurationProperties("erp.shopify")
public record ShopifyProperties(
        String clientId,
        String clientSecret,
        @DefaultValue("read_products,read_orders,read_customers,read_merchant_managed_fulfillment_orders,write_merchant_managed_fulfillment_orders") String scopes,
        @DefaultValue("2026-10") String apiVersion,
        String redirectUri,
        String webhookBaseUrl,
        String apiBaseUrl,
        @DefaultValue("10") int stateTtlMinutes,
        @DefaultValue("true") boolean jobsEnabled,
        @DefaultValue("5") int maxJobAttempts) {

    public boolean configured() {
        return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank()
                && redirectUri != null && !redirectUri.isBlank();
    }

    public boolean webhooksEnabled() {
        return webhookBaseUrl != null && !webhookBaseUrl.isBlank();
    }

    public String baseUrl(String shopDomain) {
        return apiBaseUrl != null && !apiBaseUrl.isBlank() ? apiBaseUrl.replaceAll("/$", "") + "/" + shopDomain : "https://" + shopDomain;
    }
}
