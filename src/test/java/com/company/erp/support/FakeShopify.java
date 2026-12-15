package com.company.erp.support;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * In-process stand-in for Shopify's OAuth token endpoint and GraphQL Admin API, used only by tests (the real
 * connection is verified against a development store). Each shop has its own state: products, customers, orders,
 * the currently valid access/refresh token pair (rotating), and fault injection (throttle, HTTP 500).
 */
public final class FakeShopify {

    public static final int PORT = 47613;
    public static final String BASE_URL = "http://localhost:" + PORT;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static FakeShopify instance;

    public static final class Shop {
        public final String domain;
        public final List<Map<String, Object>> products = Collections.synchronizedList(new ArrayList<>());
        public final List<Map<String, Object>> customers = Collections.synchronizedList(new ArrayList<>());
        public final List<Map<String, Object>> orders = Collections.synchronizedList(new ArrayList<>());
        public volatile String accessToken;
        public volatile String refreshToken;
        public volatile int tokenGeneration;
        public final List<Map<String, String>> tokenRequests = Collections.synchronizedList(new ArrayList<>());
        public final AtomicInteger throttleNext = new AtomicInteger();
        public volatile boolean failOrders;
        public final AtomicInteger graphqlCalls = new AtomicInteger();
        public final List<String> webhookTopics = Collections.synchronizedList(new ArrayList<>());
        public volatile boolean revoked;
        /** Simulates an app without protected customer data approval: shippingAddress null + field error. */
        public volatile boolean hideProtectedData;
        /** Simulates missing fulfillment scopes: fulfillment queries / mutations return ACCESS_DENIED. */
        public volatile boolean denyFulfillment;
        /** Units fulfilled per line item GID (by fulfillmentCreate). */
        public final Map<String, Integer> fulfilledByLine = Collections.synchronizedMap(new HashMap<>());
        /** fulfillmentCreate inputs received. */
        public final List<JsonNode> fulfillmentRequests = Collections.synchronizedList(new ArrayList<>());

        Shop(String domain) {
            this.domain = domain;
        }
    }

    private final Map<String, Shop> shops = new HashMap<>();
    private final HttpServer server;

    private FakeShopify() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", PORT), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    public static synchronized FakeShopify get() {
        if (instance == null) {
            try {
                instance = new FakeShopify();
            } catch (IOException e) {
                throw new IllegalStateException("cannot start fake Shopify on port " + PORT, e);
            }
        }
        return instance;
    }

    public synchronized Shop shop(String domain) {
        return shops.computeIfAbsent(domain, Shop::new);
    }

    // ---------------------------------------------------------------- fixtures (GraphQL node shapes)

    public static Map<String, Object> product(long id, String title, String updatedAt, Map<String, Object>... variants) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("id", "gid://shopify/Product/" + id);
        p.put("title", title);
        p.put("handle", title.toLowerCase().replace(' ', '-'));
        p.put("status", "ACTIVE");
        p.put("vendor", "ACME");
        p.put("productType", "Apparel");
        // real shops carry long HTML descriptions (> 10 000 chars broke the first live sync)
        p.put("descriptionHtml", "<p>" + title + "</p>" + "<p>detail</p>".repeat(1200));
        p.put("updatedAt", updatedAt);
        p.put("variants", Map.of("nodes", List.of(variants)));
        return p;
    }

    public static Map<String, Object> variant(long id, String sku, String title, String price, int qty) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", "gid://shopify/ProductVariant/" + id);
        v.put("sku", sku);
        v.put("title", title);
        v.put("price", price);
        v.put("inventoryQuantity", qty);
        v.put("updatedAt", "2026-11-01T00:00:00Z");
        return v;
    }

    public static Map<String, Object> customer(long id, String first, String last, String email, int orders, String spent) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("id", "gid://shopify/Customer/" + id);
        c.put("firstName", first);
        c.put("lastName", last);
        c.put("defaultEmailAddress", email == null ? null : Map.of("emailAddress", email));
        c.put("defaultPhoneNumber", null);
        c.put("numberOfOrders", String.valueOf(orders));
        c.put("amountSpent", Map.of("amount", spent, "currencyCode", "VND"));
        c.put("updatedAt", "2026-11-02T00:00:00Z");
        return c;
    }

    public static Map<String, Object> order(long id, String name, Map<String, Object> customer, String total, String financial,
            String updatedAt, Map<String, Object>... lines) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", "gid://shopify/Order/" + id);
        o.put("name", name);
        o.put("email", customer == null ? null : ((Map<?, ?>) customer.get("defaultEmailAddress")).get("emailAddress"));
        o.put("createdAt", java.time.Instant.now().minus(java.time.Duration.ofDays(5)).toString()); // inside the 30-day stats window
        o.put("updatedAt", updatedAt);
        o.put("cancelledAt", null);
        o.put("closedAt", null);
        o.put("displayFinancialStatus", financial);
        o.put("displayFulfillmentStatus", "UNFULFILLED");
        o.put("currentTotalPriceSet", Map.of("shopMoney", Map.of("amount", total, "currencyCode", "VND")));
        o.put("totalRefundedSet", Map.of("shopMoney", Map.of("amount", "0.0", "currencyCode", "VND")));
        o.put("customer", customer);
        o.put("lineItems", Map.of("nodes", List.of(lines)));
        return o;
    }

    /** Adds shipping data, a note and personalisation to an order fixture. */
    public static Map<String, Object> shipTo(Map<String, Object> order, String name, String address1, String city, String country,
            String note, Map<String, String> firstLineAttributes) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("name", name);
        a.put("company", null);
        a.put("phone", "+1 555 0100");
        a.put("address1", address1);
        a.put("address2", null);
        a.put("city", city);
        a.put("province", "CA");
        a.put("zip", "94016");
        a.put("country", country);
        a.put("countryCodeV2", "US");
        order.put("shippingAddress", a);
        order.put("note", note);
        order.put("shippingLine", Map.of("title", "Standard"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lines = (List<Map<String, Object>>) ((Map<String, Object>) order.get("lineItems")).get("nodes");
        List<Map<String, String>> attrs = new ArrayList<>();
        firstLineAttributes.forEach((k, v) -> attrs.add(Map.of("key", k, "value", v)));
        attrs.add(Map.of("key", "_hidden", "value", "internal"));
        lines.get(0).put("customAttributes", attrs);
        return order;
    }

    public static Map<String, Object> line(long id, String title, String sku, int qty, String price, long variantId) {
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("id", "gid://shopify/LineItem/" + id);
        l.put("title", title);
        l.put("variantTitle", null);
        l.put("sku", sku);
        l.put("quantity", qty);
        l.put("currentQuantity", qty);
        l.put("originalUnitPriceSet", Map.of("shopMoney", Map.of("amount", price)));
        l.put("variant", Map.of("id", "gid://shopify/ProductVariant/" + variantId));
        return l;
    }

    // ---------------------------------------------------------------- HTTP

    private void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String[] parts = path.split("/", 3); // "", shop, rest
            if (parts.length < 3) {
                respond(ex, 404, "{}");
                return;
            }
            Shop shop;
            synchronized (this) {
                shop = shops.get(parts[1]);
            }
            if (shop == null) {
                respond(ex, 404, "{}");
                return;
            }
            String rest = "/" + parts[2];
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (rest.equals("/admin/oauth/access_token")) {
                token(ex, shop, form(body));
            } else if (rest.endsWith("/graphql.json")) {
                graphql(ex, shop, body);
            } else if (rest.equals("/admin/api_permissions/current.json") && ex.getRequestMethod().equals("DELETE")) {
                shop.revoked = true;
                respond(ex, 200, "{}");
            } else {
                respond(ex, 404, "{}");
            }
        } catch (RuntimeException e) {
            respond(ex, 500, "{\"errors\":\"fake failure\"}");
        }
    }

    private void token(HttpExchange ex, Shop shop, Map<String, String> form) throws IOException {
        shop.tokenRequests.add(form);
        boolean refresh = "refresh_token".equals(form.get("grant_type"));
        if (refresh ? !form.getOrDefault("refresh_token", "").equals(shop.refreshToken) : !"good-code".equals(form.get("code"))) {
            respond(ex, 401, "{\"error\":\"invalid_request\"}");
            return;
        }
        int gen = ++shop.tokenGeneration;
        shop.accessToken = "shpat_" + shop.domain.hashCode() + "_" + gen;
        shop.refreshToken = "shprt_" + shop.domain.hashCode() + "_" + gen;
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("access_token", shop.accessToken);
        res.put("scope", "read_products,read_orders,read_customers");
        if ("1".equals(form.get("expiring")) || refresh) {
            res.put("expires_in", 3600);
            res.put("refresh_token", shop.refreshToken);
            res.put("refresh_token_expires_in", 7776000);
        }
        respond(ex, 200, JSON.writeValueAsString(res));
    }

    private void graphql(HttpExchange ex, Shop shop, String body) throws IOException {
        shop.graphqlCalls.incrementAndGet();
        String token = ex.getRequestHeaders().getFirst("X-Shopify-Access-Token");
        if (token == null || !token.equals(shop.accessToken) || shop.revoked) {
            respond(ex, 401, "{\"errors\":\"[API] Invalid API key or access token\"}");
            return;
        }
        JsonNode req = JSON.readTree(body);
        String q = req.path("query").asString();
        JsonNode vars = req.path("variables");
        if (shop.throttleNext.get() > 0 && !q.contains("shop {")) {
            shop.throttleNext.decrementAndGet();
            respond(ex, 200, "{\"errors\":[{\"message\":\"Throttled\",\"extensions\":{\"code\":\"THROTTLED\"}}],"
                    + "\"extensions\":{\"cost\":{\"requestedQueryCost\":250,\"actualQueryCost\":null,"
                    + "\"throttleStatus\":{\"maximumAvailable\":2000,\"currentlyAvailable\":50,\"restoreRate\":100}}}}");
            return;
        }
        Object data;
        List<Object> errors = new ArrayList<>();
        if ((q.contains("fulfillmentOrders(") || q.contains("fulfillmentCreate")) && shop.denyFulfillment) {
            respond(ex, 200, "{\"data\":null,\"errors\":[{\"message\":\"Access denied for fulfillmentOrders field.\","
                    + "\"extensions\":{\"code\":\"ACCESS_DENIED\"}}]}");
            return;
        }
        if (q.contains("fulfillmentOrders(")) {
            data = Map.of("order", fulfillmentOrders(shop, vars.path("id").asString()));
        } else if (q.contains("fulfillmentCreate")) {
            data = Map.of("fulfillmentCreate", fulfill(shop, vars.path("fulfillment")));
        } else if (q.contains("shop {")) {
            data = Map.of("shop", Map.of("name", "Shop " + shop.domain, "currencyCode", "VND", "ianaTimezone", "Asia/Ho_Chi_Minh",
                    "myshopifyDomain", shop.domain));
        } else if (q.contains("webhookSubscriptionCreate")) {
            shop.webhookTopics.add(vars.path("topic").asString());
            data = Map.of("webhookSubscriptionCreate", Map.of("webhookSubscription", Map.of("id", "gid://shopify/WebhookSubscription/1",
                    "topic", vars.path("topic").asString()), "userErrors", List.of()));
        } else if (q.contains("products(")) {
            data = Map.of("products", page(shop.products, vars));
        } else if (q.contains("customers(")) {
            data = Map.of("customers", page(shop.customers, vars));
        } else if (q.contains("orders(")) {
            if (shop.failOrders) {
                respond(ex, 500, "{}");
                return;
            }
            data = Map.of("orders", page(shop.hideProtectedData ? hidden(shop.orders, errors) : shop.orders, vars));
        } else if (q.contains("product(id")) {
            data = single("product", shop.products, vars);
        } else if (q.contains("order(id")) {
            data = single("order", shop.hideProtectedData ? hidden(shop.orders, errors) : shop.orders, vars);
        } else if (q.contains("customer(id")) {
            data = single("customer", shop.customers, vars);
        } else {
            respond(ex, 200, "{\"errors\":[{\"message\":\"unknown query\"}]}");
            return;
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("data", data);
        if (!errors.isEmpty()) res.put("errors", errors);
        res.put("extensions", Map.of("cost", Map.of("requestedQueryCost", 10, "actualQueryCost", 5, "throttleStatus",
                Map.of("maximumAvailable", 2000, "currentlyAvailable", 1990, "restoreRate", 100))));
        respond(ex, 200, JSON.writeValueAsString(res));
    }

    /** Copies of the orders with protected fields hidden, one field error each (as Shopify does without approval). */
    private static List<Map<String, Object>> hidden(List<Map<String, Object>> orders, List<Object> errors) {
        List<Map<String, Object>> out = new ArrayList<>();
        synchronized (orders) {
            for (int i = 0; i < orders.size(); i++) {
                Map<String, Object> copy = new LinkedHashMap<>(orders.get(i));
                copy.put("shippingAddress", null);
                out.add(copy);
                errors.add(Map.of("message", "This app is not approved to access the Customer object.", "path",
                        List.of("orders", "nodes", i, "shippingAddress"), "extensions", Map.of("code", "ACCESS_DENIED")));
            }
        }
        return out;
    }

    /** One OPEN fulfillment order per order; remaining = current quantity minus what was fulfilled. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> fulfillmentOrders(Shop shop, String orderId) {
        Map<String, Object> order;
        synchronized (shop.orders) {
            order = shop.orders.stream().filter(o -> orderId.equals(o.get("id"))).findFirst().orElse(null);
        }
        if (order == null) return null;
        List<Map<String, Object>> foLines = new ArrayList<>();
        int open = 0;
        for (Map<String, Object> li : (List<Map<String, Object>>) ((Map<String, Object>) order.get("lineItems")).get("nodes")) {
            String id = (String) li.get("id");
            int remaining = ((Integer) li.get("currentQuantity")) - shop.fulfilledByLine.getOrDefault(id, 0);
            open += remaining;
            foLines.add(Map.of("id", id.replace("LineItem", "FulfillmentOrderLineItem"), "remainingQuantity", remaining, "lineItem", Map.of("id", id)));
        }
        String fo = orderId.replace("Order", "FulfillmentOrder");
        return Map.of("fulfillmentOrders", Map.of("nodes", List.of(Map.of("id", fo, "status", open > 0 ? "OPEN" : "CLOSED",
                "lineItems", Map.of("nodes", foLines)))));
    }

    private static Map<String, Object> fulfill(Shop shop, JsonNode input) {
        shop.fulfillmentRequests.add(input);
        for (JsonNode byFo : input.path("lineItemsByFulfillmentOrder")) {
            for (JsonNode li : byFo.path("fulfillmentOrderLineItems")) {
                String line = li.path("id").asString().replace("FulfillmentOrderLineItem", "LineItem");
                shop.fulfilledByLine.merge(line, li.path("quantity").asInt(), Integer::sum);
            }
        }
        Map<String, Object> f = Map.of("id", "gid://shopify/Fulfillment/" + shop.fulfillmentRequests.size(), "status", "SUCCESS");
        return Map.of("fulfillment", f, "userErrors", List.of());
    }

    /** Cursor pagination over a snapshot; cursor = next index. Honours the updated_at:>'…' filter. */
    private static Map<String, Object> page(List<Map<String, Object>> source, JsonNode vars) {
        List<Map<String, Object>> list;
        synchronized (source) {
            list = new ArrayList<>(source);
        }
        String query = vars.path("query").isNull() ? null : vars.path("query").asString(null);
        if (query != null && query.startsWith("updated_at:>'")) {
            String since = query.substring("updated_at:>'".length(), query.length() - 1);
            list.removeIf(m -> ((String) m.get("updatedAt")).compareTo(since) <= 0);
        }
        int first = vars.path("first").asInt(10);
        int start = vars.path("after").isNull() || vars.path("after").isMissingNode() ? 0 : Integer.parseInt(vars.path("after").asString());
        int end = Math.min(list.size(), start + first);
        Map<String, Object> pageInfo = new HashMap<>();
        pageInfo.put("hasNextPage", end < list.size());
        pageInfo.put("endCursor", String.valueOf(end));
        return Map.of("pageInfo", pageInfo, "nodes", list.subList(start, end));
    }

    private static Map<String, Object> single(String root, List<Map<String, Object>> source, JsonNode vars) {
        String id = vars.path("id").asString();
        Map<String, Object> found;
        synchronized (source) {
            found = source.stream().filter(m -> id.equals(m.get("id"))).findFirst().orElse(null);
        }
        Map<String, Object> out = new HashMap<>();
        out.put(root, found);
        return out;
    }

    private static Map<String, String> form(String body) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String pair : body.split("&")) {
            if (pair.isEmpty()) continue;
            String[] kv = pair.split("=", 2);
            out.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return out;
    }

    private static void respond(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
