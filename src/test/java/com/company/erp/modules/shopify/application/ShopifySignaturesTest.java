package com.company.erp.modules.shopify.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class ShopifySignaturesTest {

    private static final String SECRET = "hush";

    @Test
    void shopDomainMustBeAnchoredMyshopifyDomain() {
        assertThat(ShopifySignatures.validShopDomain("my-shop.myshopify.com")).isTrue();
        assertThat(ShopifySignatures.validShopDomain("evil.com/my-shop.myshopify.com")).isFalse();
        assertThat(ShopifySignatures.validShopDomain("my-shop.myshopify.com.evil.com")).isFalse();
        assertThat(ShopifySignatures.validShopDomain("-shop.myshopify.com")).isFalse();
        assertThat(ShopifySignatures.normaliseShop(" https://My-Shop.myshopify.com/admin ")).isEqualTo("my-shop.myshopify.com");
        assertThat(ShopifySignatures.normaliseShop("my-shop")).isEqualTo("my-shop.myshopify.com");
    }

    @Test
    void callbackHmacIsHexOverSortedParamsWithoutHmac() {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("shop", "a.myshopify.com");
        p.put("code", "abc");
        p.put("timestamp", "1700000000");
        p.put("state", "xyz");
        String expectedMessage = "code=abc&shop=a.myshopify.com&state=xyz&timestamp=1700000000";
        String hex = java.util.HexFormat.of().formatHex(ShopifySignatures.hmac(SECRET, expectedMessage.getBytes(StandardCharsets.UTF_8)));
        assertThat(ShopifySignatures.callbackSignature(p, SECRET)).isEqualTo(hex);
        p.put("hmac", hex);
        assertThat(ShopifySignatures.verifyCallback(p, SECRET)).isTrue();
        p.put("code", "abd");
        assertThat(ShopifySignatures.verifyCallback(p, SECRET)).isFalse();
        p.put("hmac", "not-hex");
        assertThat(ShopifySignatures.verifyCallback(p, SECRET)).isFalse();
    }

    @Test
    void webhookHmacIsBase64OverRawBytes() {
        byte[] body = "{\"id\":1, \"title\":\"Áo\"}".getBytes(StandardCharsets.UTF_8);
        String sig = ShopifySignatures.webhookSignature(body, SECRET);
        assertThat(ShopifySignatures.verifyWebhook(body, sig, SECRET)).isTrue();
        // re-serialised JSON (whitespace change) must not verify: the raw body is what is signed
        assertThat(ShopifySignatures.verifyWebhook("{\"id\":1,\"title\":\"Áo\"}".getBytes(StandardCharsets.UTF_8), sig, SECRET)).isFalse();
        assertThat(ShopifySignatures.verifyWebhook(body, sig, "other")).isFalse();
        assertThat(ShopifySignatures.verifyWebhook(body, "%%%", SECRET)).isFalse();
        assertThat(ShopifySignatures.verifyWebhook(body, null, SECRET)).isFalse();
    }

    @Test
    void throttleWaitUsesBucketRefillRateAndBackoffGrows() {
        var json = JsonMapper.builder().build();
        var cost = json.readTree("{\"requestedQueryCost\":550,\"throttleStatus\":{\"currentlyAvailable\":50,\"restoreRate\":100}}");
        assertThat(ShopifyClient.throttleWait(cost)).isEqualTo(Duration.ofSeconds(5));
        assertThat(ShopifyClient.throttleWait(json.readTree("{}"))).isEqualTo(Duration.ofSeconds(1));
        assertThat(SyncJobService.backoff(1)).isEqualTo(Duration.ofSeconds(30));
        assertThat(SyncJobService.backoff(3)).isEqualTo(Duration.ofSeconds(120));
        assertThat(SyncJobService.backoff(20)).isEqualTo(Duration.ofMinutes(30));
        assertThat(ShopifySync.filter(java.time.Instant.parse("2026-11-29T10:00:00Z"), Duration.ofMinutes(10)))
                .isEqualTo("updated_at:>'2026-11-29T09:50:00Z'");
    }

    @Test
    void jobFailureDetailDropsTheSqlStatementAndItsData() {
        var sqlCause = new java.sql.SQLException("ERROR: value too long for type character varying(10000)  Call getNextException to see other errors in the batch.");
        var e = new org.springframework.dao.DataIntegrityViolationException(
                "could not execute batch [insert into products (...) values ('secret customer html')]", sqlCause);
        assertThat(SyncJobService.failureDetail(e)).isEqualTo("ERROR: value too long for type character varying(10000)");
        assertThat(SyncJobService.failureDetail(new IllegalStateException("x".repeat(1000)))).hasSize(300);
    }
}
