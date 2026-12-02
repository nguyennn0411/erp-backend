package com.company.erp.modules.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import com.company.erp.modules.products.ProductCatalog;
import com.company.erp.modules.sales.SalesImport;
import com.company.erp.modules.stores.StoreDirectory;
import com.company.erp.support.CompanyTest;

import tools.jackson.databind.JsonNode;

/**
 * Phase 4 flows over real HTTP and a real database: catalog / SKU management, warehouses, stock documents with the
 * moving average cost, negative-stock policy, idempotent posting, stock counts, warehouse-scoped permissions,
 * order reservations and fulfillment, and Purchase Request → Approval → Purchase Order → Receiving → Payment → Completion
 * (required flows 10 and 11).
 */
class InventoryProcurementIT extends CompanyTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    StoreDirectory stores;

    @Autowired
    ProductCatalog catalog;

    @Autowired
    SalesImport sales;

    // ---------------------------------------------------------------- helpers

    private UUID warehouse(String code) throws Exception {
        MvcResult r = owner.post("/api/v1/warehouses", Map.of("code", code, "name", "Kho " + code));
        assertThat(status(r)).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return id(r);
    }

    /** Creates an internal product with one variant per SKU and returns the variant ids in order. */
    private List<UUID> product(String name, String... skus) throws Exception {
        List<Map<String, Object>> variants = new ArrayList<>();
        for (String sku : skus) variants.add(Map.of("sku", sku, "title", sku.endsWith("-L") ? "L" : "Default"));
        MvcResult r = owner.post("/api/v1/products", Map.of("name", name, "variants", variants));
        assertThat(status(r)).as(r.getResponse().getContentAsString()).isEqualTo(201);
        List<UUID> ids = new ArrayList<>();
        for (String sku : skus) {
            for (JsonNode v : body(r).get("variants")) {
                if (sku.equals(v.get("sku").asString())) ids.add(UUID.fromString(v.get("id").asString()));
            }
        }
        return ids;
    }

    private MvcResult post(Client as, String type, UUID wh, UUID target, String reason, String requestId, List<Map<String, Object>> lines)
            throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("type", type, "warehouseId", wh, "lines", lines));
        if (target != null) body.put("targetWarehouseId", target);
        if (reason != null) body.put("reason", reason);
        if (requestId != null) body.put("requestId", requestId);
        return as.post("/api/v1/inventory/documents", body);
    }

    private static Map<String, Object> line(UUID variant, int qty, String cost) {
        Map<String, Object> m = new HashMap<>(Map.of("variantId", variant, "quantity", qty));
        if (cost != null) m.put("unitCost", new BigDecimal(cost));
        return m;
    }

    private JsonNode balance(UUID wh, UUID variant) throws Exception {
        JsonNode items = body(owner.get("/api/v1/inventory/balances?warehouseId=" + wh + "&variantId=" + variant)).get("items");
        return items.isEmpty() ? null : items.get(0);
    }

    // ---------------------------------------------------------------- tests

    @Test
    void catalogManagesSkusCategoriesAndBrands() throws Exception {
        UUID cat = id(owner.post("/api/v1/product-categories", Map.of("name", "Áo")));
        UUID sub = id(owner.post("/api/v1/product-categories", Map.of("name", "Áo thun", "parentId", cat)));
        assertThat(code(owner.post("/api/v1/product-categories", Map.of("name", "áo")))).isEqualTo("CATEGORY_NAME_TAKEN");
        // no cycles: a category cannot move under its own child
        long v = body(owner.get("/api/v1/product-categories")).get(0).get("version").asLong();
        assertThat(code(owner.put("/api/v1/product-categories/" + cat, Map.of("name", "Áo", "parentId", sub, "version", v))))
                .isEqualTo("CATEGORY_CYCLE");
        UUID brand = id(owner.post("/api/v1/product-brands", Map.of("name", "3ALORA")));

        MvcResult created = owner.post("/api/v1/products", Map.of("name", "Áo thun basic", "categoryId", sub, "brandId", brand,
                "variants", List.of(Map.of("sku", "TS-S", "title", "S", "unit", "cái"), Map.of("sku", "TS-M", "title", "M"))));
        assertThat(status(created)).as(created.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode p = body(created);
        assertThat(p.get("source").asString()).isEqualTo("INTERNAL");
        assertThat(p.get("categoryName").asString()).isEqualTo("Áo thun");
        assertThat(p.get("brandName").asString()).isEqualTo("3ALORA");
        assertThat(p.get("variants").size()).isEqualTo(2);

        // SKU unique per company, case-insensitive, on create / add / edit
        assertThat(code(owner.post("/api/v1/products", Map.of("name", "Trùng", "variants", List.of(Map.of("sku", "ts-s"))))))
                .isEqualTo("SKU_TAKEN");
        UUID productId = UUID.fromString(p.get("id").asString());
        assertThat(code(owner.post("/api/v1/products/" + productId + "/variants", Map.of("sku", "TS-M")))).isEqualTo("SKU_TAKEN");
        JsonNode variantS = p.get("variants").get(0).get("sku").asString().equals("TS-S") ? p.get("variants").get(0) : p.get("variants").get(1);
        MvcResult renamed = owner.put("/api/v1/products/" + productId + "/variants/" + variantS.get("id").asString(),
                Map.of("sku", "TS-S-2026", "title", "S", "unit", "cái", "version", variantS.get("version").asLong()));
        assertThat(status(renamed)).as(renamed.getResponse().getContentAsString()).isEqualTo(200);

        JsonNode lookup = body(owner.get("/api/v1/product-variants/lookup?q=ts-s-2026"));
        assertThat(lookup.size()).isEqualTo(1);
        assertThat(lookup.get(0).get("label").asString()).contains("Áo thun basic").contains("TS-S-2026");
        JsonNode filtered = body(owner.get("/api/v1/products?categoryId=" + sub)).get("items");
        assertThat(filtered.size()).isEqualTo(1);
        assertThat(code(owner.delete("/api/v1/product-categories/" + sub))).isEqualTo("CATEGORY_IN_USE");
    }

    /** Flow 10: goods in / out, transfer, adjustment, average cost, negative-stock policy, idempotency, count. */
    @Test
    void stockDocumentsKeepBalancesLedgerAndAverageCostConsistent() throws Exception {
        UUID a = warehouse("WH-A");
        UUID b = warehouse("WH-B");
        UUID item = product("Cốc sứ", "MUG-1").getFirst();

        MvcResult in1 = post(owner, "RECEIPT", a, null, null, "rcv-1", List.of(line(item, 10, "100")));
        assertThat(status(in1)).as(in1.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(body(in1).get("document").get("number").asString()).startsWith("GRN-");
        // the same request again posts nothing new
        MvcResult replay = post(owner, "RECEIPT", a, null, null, "rcv-1", List.of(line(item, 10, "100")));
        assertThat(body(replay).get("document").get("id").asString()).isEqualTo(body(in1).get("document").get("id").asString());
        assertThat(balance(a, item).get("onHand").asInt()).isEqualTo(10);

        post(owner, "RECEIPT", a, null, null, null, List.of(line(item, 10, "200")));
        JsonNode bal = balance(a, item);
        assertThat(bal.get("onHand").asInt()).isEqualTo(20);
        assertThat(bal.get("avgCost").decimalValue()).isEqualByComparingTo("150");
        assertThat(bal.get("value").decimalValue()).isEqualByComparingTo("3000");

        // issues need a reason and never go below zero (default policy)
        assertThat(code(post(owner, "ISSUE", a, null, null, null, List.of(line(item, 1, null))))).isEqualTo("REASON_REQUIRED");
        assertThat(code(post(owner, "ISSUE", a, null, "Hàng mẫu", null, List.of(line(item, 21, null))))).isEqualTo("INSUFFICIENT_STOCK");
        MvcResult issue = post(owner, "ISSUE", a, null, "Hàng mẫu", null, List.of(line(item, 5, null)));
        assertThat(status(issue)).isEqualTo(201);
        assertThat(body(issue).get("movements").get(0).get("unitCost").decimalValue()).isEqualByComparingTo("150");

        // transfer carries the average cost to the target warehouse
        MvcResult tr = post(owner, "TRANSFER", a, b, null, null, List.of(line(item, 5, null)));
        assertThat(status(tr)).as(tr.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(balance(a, item).get("onHand").asInt()).isEqualTo(10);
        assertThat(balance(b, item).get("onHand").asInt()).isEqualTo(5);
        assertThat(balance(b, item).get("avgCost").decimalValue()).isEqualByComparingTo("150");
        assertThat(code(post(owner, "TRANSFER", a, a, null, null, List.of(line(item, 1, null))))).isEqualTo("INVALID_TARGET");

        // adjustment (signed) and the allow-negative policy
        assertThat(status(post(owner, "ADJUSTMENT", b, null, "Hỏng vỡ", null, List.of(line(item, -2, null))))).isEqualTo(201);
        assertThat(balance(b, item).get("onHand").asInt()).isEqualTo(3);
        JsonNode whB = body(owner.get("/api/v1/warehouses/" + b));
        owner.put("/api/v1/warehouses/" + b, Map.of("code", "WH-B", "name", "Kho WH-B", "allowNegative", true,
                "version", whB.get("version").asLong()));
        assertThat(status(post(owner, "ISSUE", b, null, "Bán lẻ", null, List.of(line(item, 4, null))))).isEqualTo(201);
        assertThat(balance(b, item).get("onHand").asInt()).isEqualTo(-1);

        // ledger: every change is a movement whose on-hand-after matches the balance
        JsonNode moves = body(owner.get("/api/v1/inventory/movements?warehouseId=" + a + "&variantId=" + item)).get("items");
        assertThat(moves.size()).isEqualTo(4); // 2 receipts, 1 issue, 1 transfer out
        assertThat(moves.get(0).get("onHandAfter").asInt()).isEqualTo(10);
        Integer sum = jdbc.queryForObject("select sum(quantity) from stock_movements where warehouse_id = ? and variant_id = ?",
                Integer.class, a, item);
        assertThat(sum).isEqualTo(10);

        // stock count: on-hand becomes the counted quantity
        MvcResult count = owner.post("/api/v1/inventory/counts", Map.of("warehouseId", a, "reason", "Kiểm kê cuối tháng"));
        assertThat(status(count)).as(count.getResponse().getContentAsString()).isEqualTo(201);
        String countId = body(count).get("document").get("id").asString();
        assertThat(body(count).get("lines").get(0).get("expectedQuantity").asInt()).isEqualTo(10);
        owner.put("/api/v1/inventory/counts/" + countId + "/lines", Map.of("lines", List.of(Map.of("variantId", item, "counted", 7))));
        MvcResult posted = owner.post("/api/v1/inventory/counts/" + countId + "/post", null);
        assertThat(status(posted)).as(posted.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(body(posted).get("document").get("status").asString()).isEqualTo("POSTED");
        assertThat(balance(a, item).get("onHand").asInt()).isEqualTo(7);
        assertThat(code(owner.post("/api/v1/inventory/counts/" + countId + "/post", null))).isEqualTo("COUNT_CLOSED");

        JsonNode valuation = body(owner.get("/api/v1/inventory/valuation"));
        assertThat(valuation.get("currency").asString()).isEqualTo("VND");
        assertThat(valuation.get("totalValue").decimalValue()).isEqualByComparingTo("1050"); // 7 × 150 (WH-B is negative)

        // movements are immutable in the database
        try {
            jdbc.update("update stock_movements set quantity = 999 where warehouse_id = ?", a);
            throw new AssertionError("update should be rejected");
        } catch (org.springframework.dao.DataAccessException expected) {
            assertThat(expected.getMessage()).contains("append-only");
        }
        Integer audited = jdbc.queryForObject("select count(*) from audit_logs where company_id = ? and action like 'inventory.%'",
                Integer.class, companyId);
        assertThat(audited).isGreaterThanOrEqualTo(7);
    }

    @Test
    void concurrentIssuesNeverOversellTheLastUnits() throws Exception {
        UUID a = warehouse("WH-C");
        UUID item = product("Đèn bàn", "LAMP-1").getFirst();
        post(owner, "RECEIPT", a, null, null, null, List.of(line(item, 10, "50")));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> issue = () -> status(post(owner, "ISSUE", a, null, "Xuất song song", null, List.of(line(item, 6, null))));
            List<Future<Integer>> results = pool.invokeAll(List.of(issue, issue));
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> f : results) codes.add(f.get());
            assertThat(codes).containsExactlyInAnyOrder(201, 422);
        } finally {
            pool.shutdownNow();
        }
        assertThat(balance(a, item).get("onHand").asInt()).isEqualTo(4);
    }

    @Test
    void warehouseScopedRolesOnlyOperateTheirWarehouseAndAdjustmentsNeedApproval() throws Exception {
        UUID a = warehouse("WH-SA");
        UUID b = warehouse("WH-SB");
        UUID item = product("Bút bi", "PEN-1").getFirst();
        post(owner, "RECEIPT", b, null, null, null, List.of(line(item, 3, "5")));

        Member keeper = addMember("keeper", List.of(scopedRole("WAREHOUSE_MANAGER", "WAREHOUSE", a)));
        assertThat(status(post(keeper.client(), "RECEIPT", a, null, null, null, List.of(line(item, 2, "5"))))).isEqualTo(201);
        assertThat(status(post(keeper.client(), "RECEIPT", b, null, null, null, List.of(line(item, 2, "5"))))).isEqualTo(403);
        JsonNode visible = body(keeper.client().get("/api/v1/inventory/balances")).get("items");
        assertThat(visible.size()).isEqualTo(1);
        assertThat(visible.get(0).get("warehouseCode").asString()).isEqualTo("WH-SA");
        assertThat(body(keeper.client().get("/api/v1/warehouses")).size()).isEqualTo(1);

        Member purchaser = addMember("buyer", List.of(companyRole("PURCHASER")));
        assertThat(status(post(purchaser.client(), "ADJUSTMENT", a, null, "x", null, List.of(line(item, 1, null))))).isEqualTo(403);
        assertThat(status(post(purchaser.client(), "RECEIPT", a, null, null, null, List.of(line(item, 1, "5"))))).isEqualTo(403);

        // another company cannot see this company's warehouse
        Client otherOwner = loginNew("other-owner2", true);
        UUID otherCompany = createCompany(otherOwner, "Công ty khác 2");
        assertThat(status(otherOwner.in(otherCompany).get("/api/v1/warehouses/" + a))).isEqualTo(404);
    }

    /** Shopify orders: hold stock, ship partially, never over-ship, release holds when the order is cancelled. */
    @Test
    void ordersReserveShipAndReleaseStock() throws Exception {
        UUID wh = warehouse("WH-F");
        UUID variant = product("Tất len", "SOCK-1").getFirst();
        post(owner, "RECEIPT", wh, null, null, null, List.of(line(variant, 5, "20")));

        UUID store = stores.create(companyId, "Shop test");
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        catalog.importListing(companyId, store, "USD", new ProductCatalog.ListingData("gid://shopify/Product/1", "sock", "Tất len",
                "ACTIVE", null, null, null, now, List.of(new ProductCatalog.VariantData("gid://shopify/ProductVariant/11", "SOCK-1",
                        "Default", new BigDecimal("9.90"), 42, null, now))));
        SalesImport.OrderData order = new SalesImport.OrderData("gid://shopify/Order/100", "#1001", null, "PAID", "UNFULFILLED", "USD",
                new BigDecimal("39.60"), BigDecimal.ZERO, now, null, null, now, List.of(new SalesImport.ItemData(
                        "gid://shopify/LineItem/1", "Tất len", null, "SOCK-1", 4, 4, new BigDecimal("9.90"), "gid://shopify/ProductVariant/11")));
        sales.importOrder(companyId, store, null, order);
        UUID orderId = jdbc.queryForObject("select id from orders where store_id = ?", UUID.class, store);

        // Shopify quantity is shown next to ERP stock
        assertThat(balance(wh, variant).get("shopifyQuantity").asInt()).isEqualTo(42);

        MvcResult reserved = owner.post("/api/v1/orders/" + orderId + "/fulfillment/reserve", Map.of("warehouseId", wh));
        assertThat(status(reserved)).as(reserved.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(body(reserved).get("status").asString()).isEqualTo("RESERVED");
        assertThat(balance(wh, variant).get("available").asInt()).isEqualTo(1);
        // reserved units are not available to other issues
        assertThat(code(post(owner, "ISSUE", wh, null, "khác", null, List.of(line(variant, 2, null))))).isEqualTo("INSUFFICIENT_STOCK");

        String lineId = body(reserved).get("lines").get(0).get("orderItemId").asString();
        MvcResult partial = owner.post("/api/v1/orders/" + orderId + "/fulfillment/ship", Map.of("warehouseId", wh, "requestId", "ship-1",
                "trackingNumber", "VN123", "lines", List.of(Map.of("orderItemId", lineId, "quantity", 3))));
        assertThat(status(partial)).as(partial.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(body(partial).get("status").asString()).isEqualTo("PARTIAL");
        // retrying the same shipment does nothing
        owner.post("/api/v1/orders/" + orderId + "/fulfillment/ship", Map.of("warehouseId", wh, "requestId", "ship-1",
                "lines", List.of(Map.of("orderItemId", lineId, "quantity", 3))));
        JsonNode bal = balance(wh, variant);
        assertThat(bal.get("onHand").asInt()).isEqualTo(2);
        assertThat(bal.get("reserved").asInt()).isEqualTo(1);
        assertThat(code(owner.post("/api/v1/orders/" + orderId + "/fulfillment/ship", Map.of("warehouseId", wh,
                "lines", List.of(Map.of("orderItemId", lineId, "quantity", 2)))))).isEqualTo("OVER_FULFILLMENT");
        Integer saleMoves = jdbc.queryForObject("select count(*) from stock_movements where type = 'SALE' and company_id = ?",
                Integer.class, companyId);
        assertThat(saleMoves).isEqualTo(1);

        // order cancelled in Shopify → remaining hold released
        sales.importOrder(companyId, store, null, new SalesImport.OrderData("gid://shopify/Order/100", "#1001", null, "REFUNDED",
                "PARTIALLY_FULFILLED", "USD", new BigDecimal("39.60"), BigDecimal.ZERO, now, now.plusSeconds(60), null, now.plusSeconds(60),
                order.items()));
        bal = balance(wh, variant);
        assertThat(bal.get("reserved").asInt()).isEqualTo(0);
        assertThat(bal.get("available").asInt()).isEqualTo(2);
        assertThat(code(owner.post("/api/v1/orders/" + orderId + "/fulfillment/reserve", Map.of("warehouseId", wh))))
                .isEqualTo("ORDER_CANCELLED");
    }

    /** Flow 11 and the full procurement workflow. */
    @Test
    void purchaseRequestToOrderToReceivingToPaymentToCompletion() throws Exception {
        UUID wh = warehouse("WH-P");
        List<UUID> vs = product("Giấy A4", "A4-70", "A4-80");
        UUID a70 = vs.get(0);
        UUID a80 = vs.get(1);
        MvcResult sup = owner.post("/api/v1/suppliers", Map.of("code", "NCC01", "name", "Công ty Giấy Việt", "currency", "VND",
                "paymentTermsDays", 30, "email", "sales@giay.example"));
        assertThat(status(sup)).as(sup.getResponse().getContentAsString()).isEqualTo(201);
        UUID supplier = id(sup);
        owner.put("/api/v1/suppliers/" + supplier + "/products", Map.of("variantId", a70, "unitPrice", new BigDecimal("55000"),
                "supplierSku", "GV-A4-70", "leadTimeDays", 3));
        assertThat(body(owner.get("/api/v1/supplier-offers?variantId=" + a70)).get(0).get("unitPrice").decimalValue())
                .isEqualByComparingTo("55000");

        Member buyer = addMember("pr-buyer", List.of(companyRole("PURCHASER")));
        Member keeper = addMember("pr-keeper", List.of(companyRole("WAREHOUSE_MANAGER")));
        Member finance = addMember("pr-finance", List.of(companyRole("FINANCE_MANAGER")));

        MvcResult pr = buyer.client().post("/api/v1/purchase-requests", Map.of("warehouseId", wh, "reason", "Bổ sung văn phòng phẩm",
                "lines", List.of(Map.of("variantId", a70, "quantity", 100), Map.of("variantId", a80, "quantity", 20,
                        "estimatedUnitPrice", new BigDecimal("61000")))));
        assertThat(status(pr)).as(pr.getResponse().getContentAsString()).isEqualTo(201);
        UUID prId = UUID.fromString(body(pr).get("request").get("id").asString());
        assertThat(body(pr).get("request").get("number").asString()).startsWith("PR-");
        assertThat(code(finance.client().post("/api/v1/purchase-requests/" + prId + "/approve", null))).isEqualTo("INVALID_STATUS");
        assertThat(status(buyer.client().post("/api/v1/purchase-requests/" + prId + "/submit", null))).isEqualTo(200);

        // approval: not by a role without approve, not by the requester; rejection needs a reason
        assertThat(status(keeper.client().post("/api/v1/purchase-requests/" + prId + "/approve", null))).isEqualTo(403);
        Member selfApprover = addMember("pr-self", List.of(companyRole("FINANCE_MANAGER")));
        MvcResult own = selfApprover.client().post("/api/v1/purchase-requests", Map.of("warehouseId", wh,
                "lines", List.of(Map.of("variantId", a70, "quantity", 1))));
        assertThat(status(own)).isEqualTo(403); // finance managers do not raise requests
        assertThat(code(finance.client().post("/api/v1/purchase-requests/" + prId + "/reject", Map.of()))).isEqualTo("NOTE_REQUIRED");
        MvcResult approved = finance.client().post("/api/v1/purchase-requests/" + prId + "/approve", Map.of("note", "OK"));
        assertThat(status(approved)).as(approved.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(body(approved).get("request").get("status").asString()).isEqualTo("APPROVED");

        // PR → PO: prices from the supplier price list, else the estimate
        MvcResult po = buyer.client().post("/api/v1/purchase-requests/" + prId + "/order", Map.of("supplierId", supplier));
        assertThat(status(po)).as(po.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode poBody = body(po);
        UUID poId = UUID.fromString(poBody.get("order").get("id").asString());
        assertThat(poBody.get("order").get("status").asString()).isEqualTo("DRAFT");
        assertThat(poBody.get("order").get("total").decimalValue()).isEqualByComparingTo("6720000"); // 100×55,000 + 20×61,000
        assertThat(body(buyer.client().get("/api/v1/purchase-requests/" + prId)).get("request").get("status").asString())
                .isEqualTo("ORDERED");
        assertThat(code(buyer.client().post("/api/v1/purchase-requests/" + prId + "/order", Map.of("supplierId", supplier))))
                .isEqualTo("INVALID_STATUS");

        assertThat(status(buyer.client().post("/api/v1/purchase-orders/" + poId + "/place", null))).isEqualTo(200);

        // receiving: the purchaser cannot put goods into the warehouse; the warehouse manager can
        String line70 = null;
        String line80 = null;
        for (JsonNode l : body(owner.get("/api/v1/purchase-orders/" + poId)).get("lines")) {
            if (l.get("variantId").asString().equals(a70.toString())) line70 = l.get("id").asString();
            else line80 = l.get("id").asString();
        }
        assertThat(status(buyer.client().post("/api/v1/purchase-orders/" + poId + "/receipts", Map.of("requestId", "r1")))).isEqualTo(403);
        MvcResult part = keeper.client().post("/api/v1/purchase-orders/" + poId + "/receipts", Map.of("requestId", "r1",
                "lines", List.of(Map.of("lineId", line70, "quantity", 60))));
        assertThat(status(part)).as(part.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(body(part).get("order").get("status").asString()).isEqualTo("PARTIALLY_RECEIVED");
        keeper.client().post("/api/v1/purchase-orders/" + poId + "/receipts", Map.of("requestId", "r1",
                "lines", List.of(Map.of("lineId", line70, "quantity", 60)))); // replay: ignored
        assertThat(balance(wh, a70).get("onHand").asInt()).isEqualTo(60);
        assertThat(balance(wh, a70).get("avgCost").decimalValue()).isEqualByComparingTo("55000");
        assertThat(code(keeper.client().post("/api/v1/purchase-orders/" + poId + "/receipts", Map.of("requestId", "r2",
                "lines", List.of(Map.of("lineId", line70, "quantity", 41)))))).isEqualTo("OVER_RECEIPT");
        assertThat(code(keeper.client().post("/api/v1/purchase-orders/" + poId + "/receipts", Map.of("requestId", "r3",
                "exchangeRate", 25000)))).isEqualTo("INVALID_EXCHANGE_RATE");
        MvcResult rest = keeper.client().post("/api/v1/purchase-orders/" + poId + "/receipts", Map.of("requestId", "r4"));
        assertThat(status(rest)).as(rest.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(body(rest).get("order").get("status").asString()).isEqualTo("RECEIVED");
        assertThat(body(rest).get("receipts").size()).isEqualTo(2);
        assertThat(balance(wh, a70).get("onHand").asInt()).isEqualTo(100);
        assertThat(balance(wh, a80).get("onHand").asInt()).isEqualTo(20);
        assertThat(code(buyer.client().post("/api/v1/purchase-orders/" + poId + "/cancel", null))).isEqualTo("INVALID_STATUS");

        // payments: finance only, never more than outstanding; full payment completes the order
        assertThat(status(buyer.client().post("/api/v1/purchase-orders/" + poId + "/payments", Map.of("amount", 1000)))).isEqualTo(403);
        assertThat(code(finance.client().post("/api/v1/purchase-orders/" + poId + "/payments", Map.of("amount", 9_000_000))))
                .isEqualTo("OVERPAYMENT");
        JsonNode p1 = body(finance.client().post("/api/v1/purchase-orders/" + poId + "/payments", Map.of("amount", 3_000_000,
                "method", "BANK_TRANSFER", "reference", "UNC-001")));
        assertThat(p1.get("order").get("paymentStatus").asString()).isEqualTo("PARTIAL");
        assertThat(p1.get("order").get("status").asString()).isEqualTo("RECEIVED");
        JsonNode p2 = body(finance.client().post("/api/v1/purchase-orders/" + poId + "/payments", Map.of("amount", 3_720_000)));
        assertThat(p2.get("order").get("paymentStatus").asString()).isEqualTo("PAID");
        assertThat(p2.get("order").get("status").asString()).isEqualTo("COMPLETED");
        assertThat(p2.get("order").get("outstanding").decimalValue()).isEqualByComparingTo("0");

        // supplier review after delivery, once per order
        assertThat(status(owner.post("/api/v1/suppliers/" + supplier + "/reviews", Map.of("purchaseOrderId", poId, "qualityRating", 5,
                "deliveryRating", 4, "comment", "Giao đúng hẹn")))).isEqualTo(201);
        assertThat(code(owner.post("/api/v1/suppliers/" + supplier + "/reviews", Map.of("purchaseOrderId", poId, "qualityRating", 5,
                "deliveryRating", 5)))).isEqualTo("ALREADY_REVIEWED");
        assertThat(body(owner.get("/api/v1/suppliers")).get("items").get(0).get("qualityRating").asDouble()).isEqualTo(5.0);
        assertThat(code(owner.delete("/api/v1/suppliers/" + supplier))).isEqualTo("SUPPLIER_IN_USE");

        JsonNode dash = body(owner.get("/api/v1/procurement/dashboard"));
        assertThat(dash.get("ordersByStatus").get("COMPLETED").asLong()).isEqualTo(1);
        assertThat(dash.get("topSuppliers").get(0).get("amount").decimalValue()).isEqualByComparingTo("6720000");

        // every stage is audited
        List<String> actions = jdbc.queryForList("select action from audit_logs where company_id = ? and (resource_type like 'purchase%')",
                String.class, companyId);
        assertThat(actions).contains("purchase_request.created", "purchase_request.submitted", "purchase_request.approved",
                "purchase_request.ordered", "purchase_order.created", "purchase_order.ordered", "purchase_order.received",
                "purchase_order.payment_recorded", "purchase_order.completed");
    }

    @Test
    void foreignCurrencyOrdersNeedAnExchangeRateAndCancelledOrdersReopenTheRequest() throws Exception {
        UUID wh = warehouse("WH-X");
        UUID item = product("Máy in", "PRN-1").getFirst();
        UUID supplier = id(owner.post("/api/v1/suppliers", Map.of("code", "US01", "name", "US Supplier", "currency", "USD")));

        MvcResult po = owner.post("/api/v1/purchase-orders", Map.of("supplierId", supplier, "warehouseId", wh,
                "lines", List.of(Map.of("variantId", item, "quantity", 2, "unitPrice", new BigDecimal("199.99")))));
        assertThat(status(po)).as(po.getResponse().getContentAsString()).isEqualTo(201);
        UUID poId = UUID.fromString(body(po).get("order").get("id").asString());
        assertThat(body(po).get("order").get("currency").asString()).isEqualTo("USD");
        assertThat(body(po).get("order").get("total").decimalValue()).isEqualByComparingTo("399.98");
        owner.post("/api/v1/purchase-orders/" + poId + "/place", null);
        assertThat(code(owner.post("/api/v1/purchase-orders/" + poId + "/receipts", Map.of("requestId", "x1"))))
                .isEqualTo("EXCHANGE_RATE_REQUIRED");
        MvcResult rcv = owner.post("/api/v1/purchase-orders/" + poId + "/receipts", Map.of("requestId", "x2", "exchangeRate", 25400));
        assertThat(status(rcv)).as(rcv.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(balance(wh, item).get("avgCost").decimalValue()).isEqualByComparingTo("5079746"); // 199.99 × 25,400

        // cancelling an ordered PO from a request puts the request back to APPROVED
        MvcResult pr = owner.post("/api/v1/purchase-requests", Map.of("warehouseId", wh, "lines", List.of(Map.of("variantId", item,
                "quantity", 1))));
        UUID prId = UUID.fromString(body(pr).get("request").get("id").asString());
        owner.post("/api/v1/purchase-requests/" + prId + "/submit", null);
        Member approver = addMember("x-approver", List.of(companyRole("CEO")));
        assertThat(status(approver.client().post("/api/v1/purchase-requests/" + prId + "/approve", null))).isEqualTo(200);
        UUID po2 = UUID.fromString(body(owner.post("/api/v1/purchase-requests/" + prId + "/order", Map.of("supplierId", supplier)))
                .get("order").get("id").asString());
        assertThat(code(owner.post("/api/v1/purchase-orders/" + po2 + "/place", null))).isEqualTo("PRICE_REQUIRED");
        assertThat(status(owner.post("/api/v1/purchase-orders/" + po2 + "/cancel", Map.of("reason", "Đổi nhà cung cấp")))).isEqualTo(200);
        JsonNode reopened = body(owner.get("/api/v1/purchase-requests/" + prId));
        assertThat(reopened.get("request").get("status").asString()).isEqualTo("APPROVED");
        assertThat(reopened.get("canOrder").asBoolean()).isTrue();
    }

    @Test
    void selfApprovalIsForbidden() throws Exception {
        UUID wh = warehouse("WH-S");
        UUID item = product("Ghim", "PIN-1").getFirst();
        MvcResult pr = owner.post("/api/v1/purchase-requests", Map.of("warehouseId", wh, "lines", List.of(Map.of("variantId", item,
                "quantity", 1))));
        UUID prId = UUID.fromString(body(pr).get("request").get("id").asString());
        owner.post("/api/v1/purchase-requests/" + prId + "/submit", null);
        assertThat(code(owner.post("/api/v1/purchase-requests/" + prId + "/approve", null))).isEqualTo("SELF_APPROVAL_FORBIDDEN");
    }
}
