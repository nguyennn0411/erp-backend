package com.company.erp.modules.shopify;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import com.company.erp.modules.sales.SalesImport;
import com.company.erp.modules.shopify.application.ShopifyClient;
import com.company.erp.modules.shopify.application.ShopifySignatures;
import com.company.erp.modules.shopify.application.SyncJobService;
import com.company.erp.support.CompanyTest;
import com.company.erp.support.FakeShopify;

import tools.jackson.databind.JsonNode;

/**
 * Self-fulfillment of store orders against the in-process Shopify stand-in: order data needed to make and ship
 * (personalisation, shipping address, note), the fulfillment board (stages, assignment, due dates, flags when the store
 * changes or cancels an order after production started), shipments without stock, and pushing shipments with tracking
 * back to Shopify (allocation against open fulfillment orders, idempotency, missing permission → retry after approval).
 */
class FulfillmentFlowIT extends CompanyTest {

    private static final String SECRET = "test-client-secret-not-real";

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    SyncJobService jobs;
    @Autowired
    ShopifyClient client;
    @Autowired
    SalesImport sales;

    private FakeShopify fake;

    @BeforeEach
    void setUp() {
        fake = FakeShopify.get();
        client.setSleeper(d -> { });
    }

    private String newShop(String prefix) {
        String domain = (prefix + "-" + UUID.randomUUID().toString().substring(0, 8)).toLowerCase() + ".myshopify.com";
        FakeShopify.Shop s = fake.shop(domain);
        s.products.add(FakeShopify.product(501, "Christmas stocking", "2026-11-10T00:00:00Z",
                FakeShopify.variant(5011, "STK-RED", "Red plaid", "29.99", 0)));
        var buyer = FakeShopify.customer(601, "Emma", "Stone", "emma@example.com", 1, "59.98");
        s.customers.add(buyer);
        s.orders.add(FakeShopify.shipTo(FakeShopify.order(701, "#2001", buyer, "59.98", "PAID", "2026-11-20T04:00:00Z",
                FakeShopify.line(7011, "Christmas stocking", "STK-RED", 2, "29.99", 5011)),
                "Emma Stone", "1 Market St", "San Francisco", "United States", "Gift wrap please",
                orderedAttrs("Name", "Emma", "Cuff color", "Ivory")));
        s.orders.add(FakeShopify.order(702, "#2002", buyer, "29.99", "PAID", "2026-11-21T04:00:00Z",
                FakeShopify.line(7021, "Christmas stocking", "STK-RED", 1, "29.99", 5011)));
        s.orders.add(FakeShopify.order(703, "#2003", buyer, "29.99", "PAID", "2026-11-22T04:00:00Z",
                FakeShopify.line(7031, "Christmas stocking", "STK-RED", 1, "29.99", 5011)));
        return domain;
    }

    private static Map<String, String> orderedAttrs(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private UUID connect(String shop) throws Exception {
        MvcResult start = owner.post("/api/v1/shopify/oauth/start", Map.of("shopDomain", shop));
        String url = body(start).get("authorizeUrl").asString();
        assertThat(url).contains("write_merchant_managed_fulfillment_orders");
        Map<String, String> p = new LinkedHashMap<>();
        p.put("code", "good-code");
        p.put("shop", shop);
        p.put("state", url.substring(url.indexOf("state=") + 6));
        p.put("timestamp", String.valueOf(clock.instant().getEpochSecond()));
        p.put("hmac", ShopifySignatures.callbackSignature(p, SECRET));
        String qs = p.entrySet().stream().map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        String location = owner.get("/api/v1/shopify/oauth/callback?" + qs).getResponse().getHeader("Location");
        assertThat(location).contains("connected=1");
        drain();
        return UUID.fromString(location.substring("/shopify/stores/".length(), location.indexOf('?')));
    }

    private void drain() {
        int guard = 0;
        while (jobs.runDue(20) > 0 && guard++ < 20) {
            // run all due jobs
        }
    }

    private UUID orderId(UUID storeId, String name) {
        return jdbc.queryForObject("select id from orders where store_id = ? and name = ?", UUID.class, storeId, name);
    }

    private JsonNode card(String name) throws Exception {
        for (JsonNode c : body(owner.get("/api/v1/fulfillment/board?size=100&q=" + name.substring(1))).get("items")) {
            if (name.equals(c.get("orderName").asString())) return c;
        }
        // closed stages are not on the default board
        for (String stage : List.of("SHIPPED", "CANCELLED")) {
            for (JsonNode c : body(owner.get("/api/v1/fulfillment/board?stage=" + stage)).get("items")) {
                if (name.equals(c.get("orderName").asString())) return c;
            }
        }
        throw new AssertionError("no card " + name);
    }

    @Test
    void ordersCarryPersonalisationAndAddressAndMoveThroughTheBoardToAShopifyFulfillment() throws Exception {
        String shop = newShop("ful");
        UUID storeId = connect(shop);
        FakeShopify.Shop s = fake.shop(shop);

        // the shop granted the old permissions only: the UI is told to reconnect for fulfillment
        JsonNode connection = body(owner.get("/api/v1/stores/" + storeId + "/connection"));
        assertThat(connection.get("missingScopes").toString()).contains("write_merchant_managed_fulfillment_orders");

        // 1. what to make and where to send it
        UUID o1 = orderId(storeId, "#2001");
        JsonNode detail = body(owner.get("/api/v1/orders/" + o1));
        assertThat(detail.get("note").asString()).isEqualTo("Gift wrap please");
        assertThat(detail.get("shipping").get("name").asString()).isEqualTo("Emma Stone");
        assertThat(detail.get("shipping").get("city").asString()).isEqualTo("San Francisco");
        assertThat(detail.get("shippingMethod").asString()).isEqualTo("Standard");
        JsonNode attrs = detail.get("items").get(0).get("attributes");
        assertThat(attrs.size()).isEqualTo(2); // "_hidden" properties are dropped
        assertThat(attrs.get(0).get("key").asString()).isEqualTo("Name");
        assertThat(attrs.get(0).get("value").asString()).isEqualTo("Emma");

        // 2. the board: new orders, due placed + 3 handling days, personalisation on the card
        JsonNode counts = body(owner.get("/api/v1/fulfillment/counts"));
        assertThat(counts.get("byStage").get("NEW").asLong()).isEqualTo(3);
        JsonNode c1 = card("#2001");
        assertThat(c1.get("stage").asString()).isEqualTo("NEW");
        assertThat(c1.get("items").get(0).get("attributes").get(0).get("value").asString()).isEqualTo("Emma");
        assertThat(java.time.Instant.parse(c1.get("dueAt").asString()))
                .isEqualTo(java.time.Instant.parse(detail.get("order").get("placedAt").asString()).plus(java.time.Duration.ofDays(3)));

        Member staff = addMember("ful-staff", List.of(companyRole("FULFILLMENT_STAFF")));
        Member employee = addMember("ful-emp", List.of(companyRole("EMPLOYEE")));
        assertThat(status(employee.client().get("/api/v1/fulfillment/board"))).isEqualTo(403);
        MvcResult moved = staff.client().put("/api/v1/fulfillment/orders/" + o1, Map.of("stage", "IN_PRODUCTION",
                "assigneeUserId", staff.userId(), "version", c1.get("version").asLong()));
        assertThat(status(moved)).as(moved.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(body(moved).get("assigneeName").asString()).contains("ful-staff");
        assertThat(code(staff.client().put("/api/v1/fulfillment/orders/" + o1, Map.of("stage", "READY_TO_SHIP",
                "version", c1.get("version").asLong())))).isEqualTo("CONCURRENT_MODIFICATION");
        assertThat(code(staff.client().put("/api/v1/fulfillment/orders/" + o1, Map.of("stage", "SHIPPED",
                "version", body(moved).get("version").asLong())))).isEqualTo("INVALID_STAGE");
        assertThat(code(staff.client().put("/api/v1/fulfillment/orders/" + o1, Map.of("assigneeUserId", employee.userId(),
                "version", body(moved).get("version").asLong())))).isNull(); // any active member can be assigned
        // printable sheets keep the requested order
        UUID o2 = orderId(storeId, "#2002");
        JsonNode print = body(owner.get("/api/v1/fulfillment/print?orderIds=" + o2 + "," + o1));
        assertThat(print.get(0).get("orderName").asString()).isEqualTo("#2002");
        assertThat(print.get(1).get("shipping").get("address1").asString()).isEqualTo("1 Market St");

        // 3. the buyer changes the personalisation in Shopify after production started → flagged
        @SuppressWarnings("unchecked")
        Map<String, Object> shopOrder = s.orders.get(0);
        @SuppressWarnings("unchecked")
        Map<String, Object> line = ((List<Map<String, Object>>) ((Map<String, Object>) shopOrder.get("lineItems")).get("nodes")).get(0);
        line.put("customAttributes", List.of(Map.of("key", "Name", "value", "Emmy")));
        shopOrder.put("updatedAt", clock.instant().plusSeconds(3600).toString());
        owner.post("/api/v1/stores/" + storeId + "/sync", Map.of());
        drain();
        assertThat(card("#2001").get("flag").asString()).isEqualTo("CHANGED_AFTER_START");
        assertThat(body(owner.get("/api/v1/fulfillment/counts")).get("flagged").asLong()).isEqualTo(1);
        assertThat(status(staff.client().post("/api/v1/fulfillment/orders/" + o1 + "/acknowledge", null))).isEqualTo(200);
        assertThat(card("#2001").get("flag").isNull()).isTrue();

        // 4. ship without stock (made to order), tracking pushed to Shopify, buyer notified
        String rid = UUID.randomUUID().toString();
        MvcResult shipped = staff.client().post("/api/v1/orders/" + o1 + "/fulfillment/ship", Map.of("requestId", rid,
                "trackingCompany", "USPS", "trackingNumber", "9400 1000 0000 0000 0000 01", "trackingUrl", "https://tools.usps.com/x"));
        assertThat(status(shipped)).as(shipped.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(body(shipped).get("status").asString()).isEqualTo("FULFILLED");
        assertThat(body(shipped).get("fulfillments").get(0).get("storeStatus").asString()).isEqualTo("PENDING");
        staff.client().post("/api/v1/orders/" + o1 + "/fulfillment/ship", Map.of("requestId", rid)); // retried submit: no-op
        assertThat(count("select count(*) from fulfillments where order_id = ?", o1)).isEqualTo(1);
        assertThat(count("select count(*) from stock_movements where company_id = ?", companyId)).isZero();
        drain();
        assertThat(s.fulfillmentRequests).hasSize(1);
        JsonNode req = s.fulfillmentRequests.get(0);
        assertThat(req.get("notifyCustomer").asBoolean()).isTrue();
        assertThat(req.get("trackingInfo").get("company").asString()).isEqualTo("USPS");
        assertThat(req.get("lineItemsByFulfillmentOrder").get(0).get("fulfillmentOrderLineItems").get(0).get("quantity").asInt()).isEqualTo(2);
        JsonNode after = body(owner.get("/api/v1/orders/" + o1 + "/fulfillment"));
        assertThat(after.get("fulfillments").get(0).get("storeStatus").asString()).isEqualTo("SYNCED");
        assertThat(card("#2001").get("stage").asString()).isEqualTo("SHIPPED");
        // a duplicate push (e.g. a retried job) finds nothing open in Shopify and creates nothing
        UUID fulfillmentId = UUID.fromString(after.get("fulfillments").get(0).get("id").asString());
        jdbc.update("update fulfillments set shopify_status = 'FAILED' where id = ?", fulfillmentId);
        owner.post("/api/v1/orders/" + o1 + "/fulfillment/" + fulfillmentId + "/retry-store", null);
        drain();
        assertThat(s.fulfillmentRequests).hasSize(1);
        assertThat(s.fulfilledByLine.get("gid://shopify/LineItem/7011")).isEqualTo(2);

        // 5. missing permission: the push fails without retry, then succeeds after the owner approves and we retry
        s.denyFulfillment = true;
        staff.client().post("/api/v1/orders/" + o2 + "/fulfillment/ship", Map.of("trackingNumber", "LZ123", "notifyCustomer", false));
        drain();
        JsonNode failed = body(owner.get("/api/v1/orders/" + o2 + "/fulfillment")).get("fulfillments").get(0);
        assertThat(failed.get("storeStatus").asString()).isEqualTo("FAILED");
        assertThat(failed.get("storeError").asString()).contains("ACCESS_DENIED");
        assertThat(count("select count(*) from sync_jobs where store_id = ? and type = 'FULFILL' and status = 'FAILED'", storeId)).isEqualTo(1);
        s.denyFulfillment = false;
        UUID f2 = UUID.fromString(failed.get("id").asString());
        assertThat(code(employee.client().post("/api/v1/orders/" + o2 + "/fulfillment/" + f2 + "/retry-store", null))).isNotNull();
        assertThat(status(staff.client().post("/api/v1/orders/" + o2 + "/fulfillment/" + f2 + "/retry-store", null))).isEqualTo(200);
        drain();
        assertThat(body(owner.get("/api/v1/orders/" + o2 + "/fulfillment")).get("fulfillments").get(0).get("storeStatus").asString())
                .isEqualTo("SYNCED");
        assertThat(s.fulfillmentRequests.get(1).get("notifyCustomer").asBoolean()).isFalse();

        // 6. cancelled in Shopify after production started → CANCELLED and flagged
        UUID o3 = orderId(storeId, "#2003");
        JsonNode c3 = card("#2003");
        staff.client().put("/api/v1/fulfillment/orders/" + o3, Map.of("stage", "IN_PRODUCTION", "version", c3.get("version").asLong()));
        @SuppressWarnings("unchecked")
        Map<String, Object> third = s.orders.get(2);
        third.put("cancelledAt", clock.instant().plusSeconds(7200).toString());
        third.put("updatedAt", clock.instant().plusSeconds(7200).toString());
        owner.post("/api/v1/stores/" + storeId + "/sync", Map.of());
        drain();
        JsonNode cancelled = card("#2003");
        assertThat(cancelled.get("stage").asString()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("flag").asString()).isEqualTo("CANCELLED_AFTER_START");

        // 7. customers/redact also clears the shipping data and personalisation of their orders
        UUID customerId = jdbc.queryForObject("select customer_id from orders where id = ?", UUID.class, o1);
        sales.redactCustomerEmails(companyId, storeId, customerId);
        assertThat(count("select count(*) from orders where store_id = ? and (shipping_address is not null or shipping_name is not null or note is not null)",
                storeId)).isZero();
        assertThat(count("select count(*) from order_items i join orders o on o.id = i.order_id where o.store_id = ? and i.custom_attributes <> '[]'",
                storeId)).isZero();
        assertThat(count("select count(*) from audit_logs where company_id = ? and action like 'fulfillment.%'", companyId)).isGreaterThanOrEqualTo(4);
    }

    @Test
    void syncContinuesWithoutProtectedCustomerData() throws Exception {
        String shop = newShop("pcd");
        fake.shop(shop).hideProtectedData = true;
        UUID storeId = connect(shop);
        assertThat(count("select count(*) from orders where store_id = ?", storeId)).isEqualTo(3);
        UUID o1 = orderId(storeId, "#2001");
        JsonNode detail = body(owner.get("/api/v1/orders/" + o1));
        assertThat(detail.get("shipping").isNull()).isTrue();
        assertThat(detail.get("items").get(0).get("attributes").get(0).get("value").asString()).isEqualTo("Emma");
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
