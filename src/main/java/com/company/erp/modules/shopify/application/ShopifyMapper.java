package com.company.erp.modules.shopify.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.company.erp.modules.customers.CustomerImport.CustomerData;
import com.company.erp.modules.products.ProductCatalog.ListingData;
import com.company.erp.modules.products.ProductCatalog.VariantData;
import com.company.erp.modules.sales.SalesImport.ItemData;
import com.company.erp.modules.sales.SalesImport;
import com.company.erp.modules.sales.SalesImport.OrderData;

import tools.jackson.databind.JsonNode;

/** GraphQL Admin API (2026-10) documents → module import DTOs. Field selection is defined in {@link ShopifyQueries}. */
final class ShopifyMapper {

    private ShopifyMapper() {
    }

    static ListingData product(JsonNode p) {
        List<VariantData> variants = new ArrayList<>();
        for (JsonNode v : nodes(p.path("variants"))) {
            variants.add(new VariantData(text(v, "id"), text(v, "sku"), text(v, "title"), money(v.path("price")),
                    v.path("inventoryQuantity").isNull() || v.path("inventoryQuantity").isMissingNode() ? null : v.path("inventoryQuantity").asInt(),
                    null, instant(v, "updatedAt")));
        }
        return new ListingData(text(p, "id"), text(p, "handle"), text(p, "title"), text(p, "status"), text(p, "vendor"),
                text(p, "productType"), text(p, "descriptionHtml"), instant(p, "updatedAt"), variants);
    }

    static CustomerData customer(JsonNode c) {
        return new CustomerData(text(c, "id"), text(c, "firstName"), text(c, "lastName"),
                text(c.path("defaultEmailAddress"), "emailAddress"), text(c.path("defaultPhoneNumber"), "phoneNumber"),
                // UnsignedInt64 is serialised as a string
                parseLong(c.path("numberOfOrders")), money(c.path("amountSpent").path("amount")),
                text(c.path("amountSpent"), "currencyCode"), instant(c, "updatedAt"));
    }

    static OrderData order(JsonNode o) {
        List<ItemData> items = new ArrayList<>();
        for (JsonNode li : nodes(o.path("lineItems"))) {
            List<SalesImport.Attribute> attributes = new ArrayList<>();
            for (JsonNode a : li.path("customAttributes")) {
                String key = text(a, "key");
                if (key != null && !key.startsWith("_")) attributes.add(new SalesImport.Attribute(key, text(a, "value"))); // _x = hidden
            }
            items.add(new ItemData(text(li, "id"), text(li, "title"), text(li, "variantTitle"), text(li, "sku"),
                    li.path("quantity").asInt(0), li.path("currentQuantity").asInt(li.path("quantity").asInt(0)),
                    money(li.path("originalUnitPriceSet").path("shopMoney").path("amount")), text(li.path("variant"), "id"), attributes));
        }
        JsonNode total = o.path("currentTotalPriceSet").path("shopMoney");
        return new OrderData(text(o, "id"), text(o, "name"), text(o, "email"), text(o, "displayFinancialStatus"),
                text(o, "displayFulfillmentStatus"), text(total, "currencyCode"), money(total.path("amount")),
                money(o.path("totalRefundedSet").path("shopMoney").path("amount")), instant(o, "createdAt"),
                instant(o, "cancelledAt"), instant(o, "closedAt"), instant(o, "updatedAt"), items, text(o, "note"), shipping(o.path("shippingAddress")),
                text(o.path("shippingLine"), "title"));
    }

    /** Null when absent or hidden (protected customer data not granted). */
    static SalesImport.ShippingData shipping(JsonNode a) {
        if (a == null || a.isMissingNode() || a.isNull()) return null;
        return new SalesImport.ShippingData(text(a, "name"), text(a, "company"), text(a, "phone"), text(a, "address1"), text(a, "address2"),
                text(a, "city"), text(a, "province"), text(a, "zip"), text(a, "country"), text(a, "countryCodeV2"));
    }

    static Iterable<JsonNode> nodes(JsonNode connection) {
        JsonNode n = connection.path("nodes");
        if (n.isArray()) return n;
        List<JsonNode> out = new ArrayList<>();
        for (JsonNode e : connection.path("edges")) out.add(e.path("node"));
        return out;
    }

    static String text(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isMissingNode() || v.isNull() ? null : v.asString();
    }

    static Instant instant(JsonNode n, String field) {
        String s = text(n, field);
        return s == null ? null : Instant.parse(s);
    }

    static BigDecimal money(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) return BigDecimal.ZERO;
        String s = n.asString();
        return s == null || s.isBlank() ? BigDecimal.ZERO : new BigDecimal(s);
    }

    static long parseLong(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) return 0;
        return n.isNumber() ? n.asLong() : Long.parseLong(n.asString());
    }
}
