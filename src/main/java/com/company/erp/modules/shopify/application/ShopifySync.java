package com.company.erp.modules.shopify.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.company.erp.modules.customers.CustomerImport;
import com.company.erp.modules.products.ProductCatalog;
import com.company.erp.modules.sales.SalesImport;
import com.company.erp.modules.shopify.application.ShopifyClient.ShopifyApiException;
import com.company.erp.modules.shopify.domain.ShopifyConnection;
import com.company.erp.modules.shopify.repository.ShopifyConnectionRepository;
import com.company.erp.modules.stores.StoreDirectory;

import tools.jackson.databind.JsonNode;

/**
 * Pulls products, customers and orders from the GraphQL Admin API with cursor pagination and imports them
 * through the owning modules (each item in its own transaction, so a failure never leaves half a page).
 * Incremental sync filters on updated_at with an overlap window (customers' updated_at filter is day-granular).
 */
@Component
public class ShopifySync {

    static final int PRODUCTS_PAGE = 50;
    static final int CUSTOMERS_PAGE = 100;
    static final int ORDERS_PAGE = 25;
    static final Duration OVERLAP = Duration.ofMinutes(10);
    static final Duration CUSTOMER_OVERLAP = Duration.ofDays(1);

    private final ShopifyClient client;
    private final TokenService tokens;
    private final ShopifyConnectionRepository connections;
    private final ProductCatalog catalog;
    private final CustomerImport customers;
    private final SalesImport sales;
    private final StoreDirectory stores;
    private final Clock clock;

    public ShopifySync(ShopifyClient client, TokenService tokens, ShopifyConnectionRepository connections, ProductCatalog catalog,
            CustomerImport customers, SalesImport sales, StoreDirectory stores, Clock clock) {
        this.client = client;
        this.tokens = tokens;
        this.connections = connections;
        this.catalog = catalog;
        this.customers = customers;
        this.sales = sales;
        this.stores = stores;
        this.clock = clock;
    }

    /** Full (cursor reset) or incremental sync. Returns counters for the job history. */
    public Map<String, Object> sync(UUID connectionId, boolean full) {
        ShopifyConnection c = connections.findById(connectionId).orElseThrow();
        Instant startedAt = clock.instant();
        Map<String, Object> stats = new LinkedHashMap<>();
        String currency = stores.find(c.getCompanyId(), c.getStoreId()).map(StoreDirectory.StoreInfo::currency).orElse(null);

        int[] p = page(c, ShopifyQueries.PRODUCTS, "products", PRODUCTS_PAGE, filter(full ? null : c.getProductsSyncedAt(), OVERLAP),
                node -> importProduct(c, currency, node));
        stats.put("products", p[0]);
        stats.put("productsCreated", p[1]);
        int[] cu = page(c, ShopifyQueries.CUSTOMERS, "customers", CUSTOMERS_PAGE,
                filter(full ? null : c.getCustomersSyncedAt(), CUSTOMER_OVERLAP), node -> {
                    customers.importFromStore(c.getCompanyId(), c.getStoreId(), ShopifyMapper.customer(node));
                    return false;
                });
        stats.put("customers", cu[0]);
        int[] o = page(c, ShopifyQueries.ORDERS, "orders", ORDERS_PAGE, filter(full ? null : c.getOrdersSyncedAt(), OVERLAP),
                node -> importOrder(c, node));
        stats.put("orders", o[0]);
        stats.put("ordersCreated", o[1]);

        ShopifyConnection fresh = connections.findById(connectionId).orElseThrow();
        fresh.synced(startedAt, startedAt, startedAt);
        connections.save(fresh);
        return stats;
    }

    /** Re-reads one resource by its GraphQL id (webhook processing) and imports it. Returns false if it no longer exists. */
    public boolean refreshResource(UUID connectionId, String gid) {
        ShopifyConnection c = connections.findById(connectionId).orElseThrow();
        if (gid.contains("/Product/")) {
            JsonNode n = gql(c, ShopifyQueries.PRODUCT, Map.of("id", gid)).path("product");
            if (n.isNull() || n.isMissingNode()) return false;
            String currency = stores.find(c.getCompanyId(), c.getStoreId()).map(StoreDirectory.StoreInfo::currency).orElse(null);
            importProduct(c, currency, n);
        } else if (gid.contains("/Order/")) {
            JsonNode n = gql(c, ShopifyQueries.ORDER, Map.of("id", gid)).path("order");
            if (n.isNull() || n.isMissingNode()) return false;
            importOrder(c, n);
        } else if (gid.contains("/Customer/")) {
            JsonNode n = gql(c, ShopifyQueries.CUSTOMER, Map.of("id", gid)).path("customer");
            if (n.isNull() || n.isMissingNode()) return false;
            customers.importFromStore(c.getCompanyId(), c.getStoreId(), ShopifyMapper.customer(n));
        } else {
            return false;
        }
        return true;
    }

    public JsonNode shopInfo(UUID connectionId) {
        ShopifyConnection c = connections.findById(connectionId).orElseThrow();
        return gql(c, ShopifyQueries.SHOP, Map.of()).path("shop");
    }

    /** Registers webhook subscriptions; returns the number created (errors are reported per topic). */
    public Map<String, Object> registerWebhooks(UUID connectionId, String callbackUri) {
        ShopifyConnection c = connections.findById(connectionId).orElseThrow();
        Map<String, Object> result = new LinkedHashMap<>();
        for (String topic : ShopifyQueries.WEBHOOK_TOPICS) {
            JsonNode r = gql(c, ShopifyQueries.WEBHOOK_CREATE, Map.of("topic", topic, "webhookSubscription", Map.of("uri", callbackUri)))
                    .path("webhookSubscriptionCreate");
            JsonNode errors = r.path("userErrors");
            // "already taken" means the subscription exists: idempotent re-registration
            result.put(topic, errors.isEmpty() ? "CREATED" : errors.get(0).path("message").asString("error"));
        }
        return result;
    }

    // ----------------------------------------------------------------

    private interface NodeImporter {
        /** Returns true when a new record was created. */
        boolean accept(JsonNode node);
    }

    private int[] page(ShopifyConnection c, String query, String root, int size, String filter, NodeImporter importer) {
        int count = 0;
        int created = 0;
        String after = null;
        do {
            Map<String, Object> vars = new HashMap<>();
            vars.put("first", size);
            vars.put("after", after);
            vars.put("query", filter);
            JsonNode conn = gql(c, query, vars).path(root);
            for (JsonNode node : ShopifyMapper.nodes(conn)) {
                if (importer.accept(node)) created++;
                count++;
            }
            JsonNode info = conn.path("pageInfo");
            after = info.path("hasNextPage").asBoolean(false) ? info.path("endCursor").asString(null) : null;
        } while (after != null);
        return new int[] {count, created};
    }

    private boolean importProduct(ShopifyConnection c, String currency, JsonNode node) {
        return catalog.importListing(c.getCompanyId(), c.getStoreId(), currency, ShopifyMapper.product(node)).productCreated();
    }

    private boolean importOrder(ShopifyConnection c, JsonNode node) {
        JsonNode cust = node.path("customer");
        UUID customerId = null;
        if (!cust.isNull() && !cust.isMissingNode() && cust.path("id").isString()) {
            customerId = customers.importFromStore(c.getCompanyId(), c.getStoreId(), ShopifyMapper.customer(cust));
        }
        return sales.importOrder(c.getCompanyId(), c.getStoreId(), customerId, ShopifyMapper.order(node));
    }

    /** Executes with a valid token; on a rejected token refreshes once (rotation) and retries. */
    /** GraphQL call with the connection's token, refreshing it once on AUTH. */
    JsonNode gql(ShopifyConnection c, String query, Map<String, Object> vars) {
        String token = tokens.accessToken(c.getId(), false);
        try {
            return client.graphql(c.getShopDomain(), token, query, vars);
        } catch (ShopifyApiException e) {
            if (!"AUTH".equals(e.code())) throw e;
            String refreshed = tokens.accessToken(c.getId(), true);
            return client.graphql(c.getShopDomain(), refreshed, query, vars);
        }
    }

    static String filter(Instant since, Duration overlap) {
        return since == null ? null : "updated_at:>'" + since.minus(overlap).truncatedTo(java.time.temporal.ChronoUnit.SECONDS) + "'";
    }
}
