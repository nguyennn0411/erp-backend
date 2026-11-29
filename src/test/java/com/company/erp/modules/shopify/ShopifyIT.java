package com.company.erp.modules.shopify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import com.company.erp.modules.shopify.application.ShopifyClient;
import com.company.erp.modules.shopify.application.ShopifySignatures;
import com.company.erp.modules.shopify.application.SyncJobService;
import com.company.erp.support.CompanyTest;
import com.company.erp.support.FakeShopify;

import tools.jackson.databind.JsonNode;

/**
 * Flows 8, 9 and 14 against an in-process Shopify stand-in: OAuth (state, HMAC, shop, replay), expiring tokens with
 * refresh rotation, full/incremental sync, multi-store dedupe, webhooks (HMAC on raw body, idempotency, uninstall,
 * compliance), throttling/backoff, job retry, tenant and store-scope isolation. The real connection is BLOCKED until
 * development-store credentials are provided.
 */
class ShopifyIT extends CompanyTest {

    private static final String SECRET = "test-client-secret-not-real";

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    SyncJobService jobs;
    @Autowired
    ShopifyClient client;

    private final AtomicInteger sleeps = new AtomicInteger();
    private FakeShopify fake;

    @BeforeEach
    void setUp() {
        fake = FakeShopify.get();
        client.setSleeper(d -> sleeps.incrementAndGet());
    }

    private String newShop(String prefix) {
        String domain = (prefix + "-" + UUID.randomUUID().toString().substring(0, 8)).toLowerCase() + ".myshopify.com";
        FakeShopify.Shop s = fake.shop(domain);
        s.products.add(FakeShopify.product(101, "Áo thun", "2026-11-10T00:00:00Z",
                FakeShopify.variant(1011, "TSHIRT-S", "S", "199000.00", 10), FakeShopify.variant(1012, "TSHIRT-M", "M", "199000.00", 4)));
        s.products.add(FakeShopify.product(102, "Mũ", "2026-11-11T00:00:00Z", FakeShopify.variant(1021, "CAP-1", "Default", "99000.00", 7)));
        var alice = FakeShopify.customer(201, "Alice", "Nguyen", "alice@example.com", 2, "397000.0");
        var bob = FakeShopify.customer(202, "Bob", "Tran", "bob@example.com", 1, "99000.0");
        s.customers.add(alice);
        s.customers.add(bob);
        s.orders.add(FakeShopify.order(301, "#1001", alice, "398000.0", "PAID", "2026-11-20T04:00:00Z",
                FakeShopify.line(3011, "Áo thun", "TSHIRT-S", 2, "199000.00", 1011)));
        s.orders.add(FakeShopify.order(302, "#1002", bob, "99000.0", "PENDING", "2026-11-21T04:00:00Z",
                FakeShopify.line(3021, "Mũ", "CAP-1", 1, "99000.00", 1021)));
        return domain;
    }

    private String startState(Client as, String shop) throws Exception {
        MvcResult r = as.post("/api/v1/shopify/oauth/start", Map.of("shopDomain", shop));
        assertThat(status(r)).as(r.getResponse().getContentAsString()).isEqualTo(200);
        String url = body(r).get("authorizeUrl").asString();
        assertThat(url).startsWith("https://" + shop + "/admin/oauth/authorize?client_id=test-client-id")
                .contains("scope=read_products%2Cread_orders%2Cread_customers").contains("redirect_uri=https%3A%2F%2Ferp.test");
        return url.substring(url.indexOf("state=") + 6);
    }

    private Map<String, String> callbackParams(String shop, String state, long timestamp) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("code", "good-code");
        p.put("shop", shop);
        p.put("state", state);
        p.put("timestamp", String.valueOf(timestamp));
        p.put("hmac", ShopifySignatures.callbackSignature(p, SECRET));
        return p;
    }

    private String callback(Client as, Map<String, String> params) throws Exception {
        String qs = params.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
        MvcResult r = as.get("/api/v1/shopify/oauth/callback?" + qs);
        assertThat(status(r)).isEqualTo(302);
        return r.getResponse().getHeader("Location");
    }

    private UUID connect(Client as, String shop) throws Exception {
        String location = callback(as, callbackParams(shop, startState(as, shop), clock.instant().getEpochSecond()));
        assertThat(location).as(location).contains("connected=1");
        UUID storeId = UUID.fromString(location.substring("/shopify/stores/".length(), location.indexOf('?')));
        drain();
        return storeId;
    }

    private void drain() {
        int guard = 0;
        while (jobs.runDue(20) > 0 && guard++ < 20) {
            // run all due jobs
        }
    }

    private MvcResult webhook(String topic, String shop, String webhookId, String body, String secret) throws Exception {
        byte[] raw = body.getBytes(StandardCharsets.UTF_8);
        return mvc.perform(post("/api/v1/shopify/webhooks").contentType(MediaType.APPLICATION_JSON).content(raw)
                .header("X-Shopify-Topic", topic).header("X-Shopify-Shop-Domain", shop)
                .header("X-Shopify-Hmac-Sha256", ShopifySignatures.webhookSignature(raw, secret))
                .header("X-Shopify-Webhook-Id", webhookId).header("X-Shopify-Event-Id", "evt-" + webhookId)
                .header("X-Shopify-API-Version", "2026-10").header("X-Shopify-Triggered-At", "2026-11-29T10:00:00Z")).andReturn();
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    @Test
    void oauthRejectsBadShopsSignaturesStatesAndReplays() throws Exception {
        assertThat(body(owner.get("/api/v1/shopify/status")).get("configured").asBoolean()).isTrue();
        assertThat(code(owner.post("/api/v1/shopify/oauth/start", Map.of("shopDomain", "evil.com/x.myshopify.com"))))
                .isEqualTo("INVALID_SHOP_DOMAIN");
        Member employee = addMember("sh-emp", List.of(companyRole("EMPLOYEE")));
        assertThat(status(employee.client().post("/api/v1/shopify/oauth/start", Map.of("shopDomain", "a.myshopify.com")))).isEqualTo(403);

        String shop = newShop("oauth");
        long now = clock.instant().getEpochSecond();

        Map<String, String> tampered = callbackParams(shop, startState(owner, shop), now);
        tampered.put("code", "other-code"); // hmac no longer matches
        assertThat(callback(owner, tampered)).contains("error=OAUTH_HMAC_INVALID");

        String state = startState(owner, shop);
        Member otherAdmin = addMember("sh-admin2", List.of(companyRole("OWNER")));
        assertThat(callback(otherAdmin.client(), callbackParams(shop, state, now))).contains("error=OAUTH_STATE_INVALID");
        // the state was consumed by the failed attempt: replay is rejected too
        assertThat(callback(owner, callbackParams(shop, state, now))).contains("error=OAUTH_STATE_INVALID");

        assertThat(callback(owner, callbackParams(shop, startState(owner, shop), now - 3600))).contains("error=OAUTH_EXPIRED");
        assertThat(callback(owner, callbackParams("another-" + shop, startState(owner, shop), now))).contains("error=INVALID_SHOP_DOMAIN");
        assertThat(fake.shop(shop).tokenRequests).isEmpty(); // no code exchange happened for any rejected callback
    }

    @Test
    void connectStoresEncryptedExpiringTokensAndFullSyncIsIdempotent() throws Exception {
        String shop = newShop("sync");
        UUID storeId = connect(owner, shop);

        assertThat(fake.shop(shop).tokenRequests.get(0)).containsEntry("expiring", "1");
        JsonNode conn = body(owner.get("/api/v1/stores/" + storeId + "/connection"));
        assertThat(conn.get("expiringToken").asBoolean()).isTrue();
        assertThat(conn.toString()).doesNotContain("shpat_").doesNotContain("shprt_");
        Map<String, Object> row = jdbc.queryForMap("select access_token_enc, refresh_token_enc from shopify_connections where store_id = ?", storeId);
        assertThat((String) row.get("access_token_enc")).startsWith("v1:").doesNotContain("shpat_");
        assertThat((String) row.get("refresh_token_enc")).startsWith("v1:").doesNotContain("shprt_");
        assertThat(fake.shop(shop).webhookTopics).contains("ORDERS_UPDATED", "APP_UNINSTALLED", "PRODUCTS_DELETE");

        JsonNode store = body(owner.get("/api/v1/stores/" + storeId));
        assertThat(store.get("connectionStatus").asString()).isEqualTo("CONNECTED");
        assertThat(store.get("currency").asString()).isEqualTo("VND");
        assertThat(count("select count(*) from products where company_id = ?", companyId)).isEqualTo(2);
        assertThat(count("select count(*) from product_variants where company_id = ?", companyId)).isEqualTo(3);
        assertThat(count("select count(*) from customers where company_id = ?", companyId)).isEqualTo(2);
        assertThat(count("select count(*) from orders where company_id = ?", companyId)).isEqualTo(2);
        JsonNode orders = body(owner.get("/api/v1/orders?storeId=" + storeId));
        JsonNode first = null;
        for (JsonNode o : orders.get("items")) if (o.get("name").asString().equals("#1001")) first = o;
        assertThat(first.get("customerName").asString()).isEqualTo("Alice Nguyen");
        assertThat(new java.math.BigDecimal(first.get("totalPrice").asString())).isEqualByComparingTo("398000");
        JsonNode detail = body(owner.get("/api/v1/orders/" + first.get("id").asString()));
        assertThat(detail.get("items").get(0).get("variantId").isNull()).isFalse(); // linked to the internal variant

        // a second full sync updates in place: no duplicates
        assertThat(status(owner.post("/api/v1/stores/" + storeId + "/sync", Map.of("full", true)))).isEqualTo(202);
        drain();
        assertThat(count("select count(*) from products where company_id = ?", companyId)).isEqualTo(2);
        assertThat(count("select count(*) from customers where company_id = ?", companyId)).isEqualTo(2);
        assertThat(count("select count(*) from orders where company_id = ?", companyId)).isEqualTo(2);
        assertThat(count("select count(*) from order_items oi join orders o on o.id = oi.order_id where o.company_id = ?", companyId)).isEqualTo(2);
        JsonNode jobsPage = body(owner.get("/api/v1/stores/" + storeId + "/sync-jobs"));
        assertThat(jobsPage.toString()).contains("FULL_SYNC").contains("SUCCEEDED");

        JsonNode dash = body(owner.get("/api/v1/sync/dashboard"));
        JsonNode rowDash = dash.get("stores").get(0);
        assertThat(rowDash.get("orders30d").asLong()).isEqualTo(2);
        assertThat(new java.math.BigDecimal(rowDash.get("revenue30d").asString())).isEqualByComparingTo("497000");
    }

    @Test
    void secondStoreReusesProductsBySkuAndCustomersByEmail() throws Exception {
        connect(owner, newShop("store-a"));
        String shopB = newShop("store-b"); // same SKUs and emails, different Shopify ids
        FakeShopify.Shop b = fake.shop(shopB);
        b.products.clear();
        b.products.add(FakeShopify.product(901, "Áo thun (B)", "2026-11-10T00:00:00Z",
                FakeShopify.variant(9011, "TSHIRT-S", "S", "189000.00", 3)));
        UUID storeB = connect(owner, shopB);

        assertThat(count("select count(*) from products where company_id = ?", companyId)).isEqualTo(2);
        assertThat(count("select count(*) from product_variants where company_id = ?", companyId)).isEqualTo(3);
        assertThat(count("select count(*) from store_product_listings where company_id = ?", companyId)).isEqualTo(3);
        assertThat(count("select count(*) from customers where company_id = ?", companyId)).isEqualTo(2);
        assertThat(count("select count(*) from customer_store_links where company_id = ?", companyId)).isEqualTo(4);
        String productId = jdbc.queryForObject("select product_id from product_variants where company_id = ? and sku = 'TSHIRT-S'",
                String.class, companyId);
        JsonNode product = body(owner.get("/api/v1/products/" + productId));
        assertThat(product.get("listings").size()).isEqualTo(2);
        assertThat(product.toString()).contains(storeB.toString()).contains("189000");
    }

    @Test
    void webhooksAreVerifiedDeduplicatedAndProcessedAsync() throws Exception {
        String shop = newShop("hook");
        UUID storeId = connect(owner, shop);

        String orderBody = "{\"id\":301,\"admin_graphql_api_id\":\"gid://shopify/Order/301\",\"financial_status\":\"refunded\"}";
        assertThat(webhook("orders/updated", shop, "wh-bad-" + storeId, orderBody, "wrong-secret").getResponse().getStatus()).isEqualTo(401);
        assertThat(count("select count(*) from shopify_webhook_events where webhook_id = ?", "wh-bad-" + storeId)).isZero();

        // Shopify state changes, then the webhook arrives
        FakeShopify.Shop s = fake.shop(shop);
        Map<String, Object> order = s.orders.get(0);
        order.put("displayFinancialStatus", "REFUNDED");
        order.put("totalRefundedSet", Map.of("shopMoney", Map.of("amount", "398000.0", "currencyCode", "VND")));
        order.put("updatedAt", "2026-11-25T00:00:00Z");
        String webhookId = "wh-" + storeId;
        assertThat(webhook("orders/updated", shop, webhookId, orderBody, SECRET).getResponse().getStatus()).isEqualTo(200);
        assertThat(webhook("orders/updated", shop, webhookId, orderBody, SECRET).getResponse().getStatus()).isEqualTo(200); // redelivery
        assertThat(count("select count(*) from shopify_webhook_events where webhook_id = ?", webhookId)).isEqualTo(1);
        assertThat(count("select count(*) from sync_jobs where store_id = ? and type = 'WEBHOOK'", storeId)).isEqualTo(1);
        drain();
        assertThat(jdbc.queryForObject("select financial_status from orders where store_id = ? and name = '#1001'", String.class, storeId))
                .isEqualTo("REFUNDED");
        assertThat(jdbc.queryForObject("select status from shopify_webhook_events where webhook_id = ?", String.class, webhookId))
                .isEqualTo("PROCESSED");
        JsonNode dash = body(owner.get("/api/v1/sync/dashboard")).get("stores").get(0);
        assertThat(dash.get("refundRate30d").asDouble()).isEqualTo(0.5);

        // compliance: customers/redact erases the customer's personal data and the order email
        String redact = "{\"shop_id\":1,\"shop_domain\":\"" + shop + "\",\"customer\":{\"id\":201,\"email\":\"alice@example.com\"},\"orders_to_redact\":[301]}";
        assertThat(webhook("customers/redact", shop, "wh-red-" + storeId, redact, SECRET).getResponse().getStatus()).isEqualTo(200);
        drain();
        Map<String, Object> alice = jdbc.queryForMap("select full_name, email, status from customers c join customer_store_links l"
                + " on l.customer_id = c.id where l.store_id = ? and l.external_id = 'gid://shopify/Customer/201'", storeId);
        assertThat(alice.get("email")).isNull();
        assertThat(alice.get("status")).isEqualTo("REDACTED");
        assertThat(jdbc.queryForObject("select email from orders where store_id = ? and name = '#1001'", String.class, storeId)).isNull();
        assertThat(jdbc.queryForObject("select payload is null from shopify_webhook_events where webhook_id = ?", Boolean.class,
                "wh-red-" + storeId)).isTrue();

        // app/uninstalled: credentials erased, store disconnected, pending jobs cancelled
        assertThat(webhook("app/uninstalled", shop, "wh-un-" + storeId, "{\"id\":1,\"myshopify_domain\":\"" + shop + "\"}", SECRET)
                .getResponse().getStatus()).isEqualTo(200);
        drain();
        assertThat(body(owner.get("/api/v1/stores/" + storeId)).get("connectionStatus").asString()).isEqualTo("DISCONNECTED");
        assertThat(jdbc.queryForObject("select access_token_enc is null and refresh_token_enc is null from shopify_connections"
                + " where store_id = ?", Boolean.class, storeId)).isTrue();
        assertThat(code(owner.post("/api/v1/stores/" + storeId + "/sync", Map.of()))).isEqualTo("STORE_NOT_CONNECTED");

        // shop/redact (48h after uninstall) still finds the shop and removes the remaining personal data + connection
        assertThat(webhook("shop/redact", shop, "wh-shop-" + storeId, "{\"shop_id\":1,\"shop_domain\":\"" + shop + "\"}", SECRET)
                .getResponse().getStatus()).isEqualTo(200);
        drain();
        assertThat(count("select count(*) from shopify_connections where store_id = ?", storeId)).isZero();
        assertThat(count("select count(*) from customer_store_links where store_id = ? and redacted_at is null", storeId)).isZero();
    }

    @Test
    void expiredAccessTokenIsRefreshedWithRotationAndThrottlingIsRetried() throws Exception {
        String shop = newShop("token");
        UUID storeId = connect(owner, shop);
        FakeShopify.Shop s = fake.shop(shop);
        String firstRefresh = s.refreshToken;

        jdbc.update("update shopify_connections set access_token_expires_at = now() - interval '1 minute' where store_id = ?", storeId);
        s.throttleNext.set(2);
        int sleepsBefore = sleeps.get();
        s.products.add(FakeShopify.product(103, "Túi", java.time.Instant.now().toString(), FakeShopify.variant(1031, "BAG-1", "Default", "150000.00", 1)));
        assertThat(status(owner.post("/api/v1/stores/" + storeId + "/sync", Map.of()))).isEqualTo(202);
        drain();

        var refresh = s.tokenRequests.stream().filter(f -> "refresh_token".equals(f.get("grant_type"))).toList();
        assertThat(refresh).hasSize(1);
        assertThat(refresh.get(0)).containsEntry("refresh_token", firstRefresh);
        assertThat(sleeps.get() - sleepsBefore).isGreaterThanOrEqualTo(2); // throttled twice, backed off, then succeeded
        assertThat(count("select count(*) from products where company_id = ?", companyId)).isEqualTo(3);

        // the rotated refresh token is the one used next time
        jdbc.update("update shopify_connections set access_token_expires_at = now() - interval '1 minute' where store_id = ?", storeId);
        String rotated = s.refreshToken;
        owner.post("/api/v1/stores/" + storeId + "/sync", Map.of());
        drain();
        var refresh2 = s.tokenRequests.stream().filter(f -> "refresh_token".equals(f.get("grant_type"))).toList();
        assertThat(refresh2).hasSize(2);
        assertThat(refresh2.get(1)).containsEntry("refresh_token", rotated);
    }

    @Test
    void failingJobsAreRetriedWithBackoffThenCanBeRetriedManually() throws Exception {
        String shop = newShop("fail");
        UUID storeId = connect(owner, shop);
        fake.shop(shop).failOrders = true;
        owner.post("/api/v1/stores/" + storeId + "/sync", Map.of());
        drain();
        Map<String, Object> job = jdbc.queryForMap("select id, status, attempts, last_error, run_after > now() as later from sync_jobs"
                + " where store_id = ? and type = 'INCREMENTAL_SYNC' order by created_at desc limit 1", storeId);
        assertThat(job.get("status")).isEqualTo("QUEUED"); // retry scheduled with backoff
        assertThat(job.get("attempts")).isEqualTo(1);
        assertThat((Boolean) job.get("later")).isTrue();
        assertThat((String) job.get("last_error")).contains("HTTP");

        // exhaust the attempts by moving run_after into the past
        for (int i = 0; i < 6; i++) {
            jdbc.update("update sync_jobs set run_after = now() - interval '1 second' where id = ?", job.get("id"));
            drain();
        }
        assertThat(jdbc.queryForObject("select status from sync_jobs where id = ?", String.class, job.get("id"))).isEqualTo("FAILED");
        assertThat(body(owner.get("/api/v1/sync/dashboard")).get("recentFailures").size()).isGreaterThan(0);

        fake.shop(shop).failOrders = false;
        MvcResult retry = owner.post("/api/v1/sync-jobs/" + job.get("id") + "/retry", null);
        assertThat(status(retry)).isEqualTo(200);
        drain();
        assertThat(jdbc.queryForObject("select status from sync_jobs where id = ?", String.class, job.get("id"))).isEqualTo("SUCCEEDED");
    }

    @Test
    void storesAndOrdersAreIsolatedByCompanyAndStoreScope() throws Exception {
        UUID storeA = connect(owner, newShop("iso-a"));
        UUID storeB = connect(owner, newShop("iso-b"));
        Member salesA = addMember("sales-a", List.of(scopedRole("SALES_MANAGER", "STORE", storeA)));
        JsonNode visible = body(salesA.client().get("/api/v1/stores"));
        assertThat(visible.size()).isEqualTo(1);
        assertThat(visible.get(0).get("id").asString()).isEqualTo(storeA.toString());
        assertThat(status(salesA.client().get("/api/v1/stores/" + storeB))).isEqualTo(403);
        JsonNode orders = body(salesA.client().get("/api/v1/orders"));
        assertThat(orders.get("totalElements").asLong()).isEqualTo(2);
        orders.get("items").forEach(o -> assertThat(o.get("storeId").asString()).isEqualTo(storeA.toString()));
        assertThat(status(salesA.client().get("/api/v1/orders?storeId=" + storeB))).isEqualTo(403);
        assertThat(status(salesA.client().post("/api/v1/stores/" + storeA + "/disconnect", null))).isEqualTo(403);

        Client otherOwner = loginNew("sh-other", true);
        Client other = otherOwner.in(createCompany(otherOwner, "Công ty khác"));
        assertThat(status(other.get("/api/v1/stores/" + storeA))).isEqualTo(404);
        assertThat(body(other.get("/api/v1/orders")).get("totalElements").asLong()).isZero();
        assertThat(body(other.get("/api/v1/customers")).get("totalElements").asLong()).isZero();
        String orderId = jdbc.queryForObject("select id::text from orders where store_id = ? limit 1", String.class, storeA);
        assertThat(status(other.get("/api/v1/orders/" + orderId))).isEqualTo(404);
        String jobId = jdbc.queryForObject("select id::text from sync_jobs where store_id = ? limit 1", String.class, storeA);
        assertThat(status(other.post("/api/v1/sync-jobs/" + jobId + "/retry", null))).isEqualTo(404);

        // the same shop cannot be connected twice
        String shopA = jdbc.queryForObject("select shop_domain from stores where id = ?", String.class, storeA);
        assertThat(code(other.post("/api/v1/shopify/oauth/start", Map.of("shopDomain", shopA)))).isEqualTo("SHOP_ALREADY_CONNECTED");

        // manual disconnect revokes at Shopify and erases credentials
        assertThat(status(owner.post("/api/v1/stores/" + storeA + "/disconnect", null))).isEqualTo(204);
        assertThat(fake.shop(shopA).revoked).isTrue();
        assertThat(body(owner.get("/api/v1/stores/" + storeA)).get("connectionStatus").asString()).isEqualTo("DISCONNECTED");
    }
}
