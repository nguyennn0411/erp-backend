package com.company.erp.modules.sales.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

import com.company.erp.modules.sales.SalesImport;
import com.company.erp.modules.sales.domain.SalesOrder;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** JSON columns of orders (shipping address, line properties) and the change signature of an order's items. */
final class OrderJson {

    private OrderJson() {
    }

    static String write(JsonMapper json, Object value) {
        return json.writeValueAsString(value);
    }

    static List<SalesImport.Attribute> attributes(JsonMapper json, String stored) {
        List<SalesImport.Attribute> out = new ArrayList<>();
        if (stored == null || stored.isBlank()) return out;
        for (JsonNode n : json.readTree(stored)) {
            String key = n.path("key").asString(null);
            if (key != null) out.add(new SalesImport.Attribute(key, n.path("value").isNull() ? null : n.path("value").asString(null)));
        }
        return out;
    }

    static SalesImport.ShippingData shipping(JsonMapper json, SalesOrder o) {
        if (o.getShippingAddress() == null) {
            return o.getShippingName() == null ? null
                    : new SalesImport.ShippingData(o.getShippingName(), null, o.getShippingPhone(), null, null, null, null, null, null, null);
        }
        return json.readValue(o.getShippingAddress(), SalesImport.ShippingData.class);
    }

    /**
     * Fingerprint of what has to be made / shipped: line ids, current quantities and personalisation. A different value on
     * re-import means the store changed the order.
     */
    static String signature(List<SalesImport.ItemData> items) {
        StringBuilder sb = new StringBuilder();
        items.stream().sorted(Comparator.comparing(SalesImport.ItemData::externalId, Comparator.nullsFirst(String::compareTo))).forEach(i -> {
            sb.append(i.externalId()).append('|').append(i.currentQuantity()).append('|').append(i.externalVariantId()).append('|');
            if (i.attributes() != null) i.attributes().forEach(a -> sb.append(a.key()).append('=').append(a.value()).append(';'));
            sb.append('\n');
        });
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
