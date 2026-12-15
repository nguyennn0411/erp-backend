package com.company.erp.modules.shopify.application;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.inventory.ShipmentDirectory;
import com.company.erp.modules.inventory.ShipmentRecordedEvent;
import com.company.erp.modules.sales.OrderLookup;
import com.company.erp.modules.shopify.application.ShopifyClient.ShopifyApiException;
import com.company.erp.modules.shopify.domain.ShopifyConnection;
import com.company.erp.modules.shopify.domain.SyncJob;
import com.company.erp.modules.shopify.repository.ShopifyConnectionRepository;

import tools.jackson.databind.JsonNode;

/**
 * Pushes shipments recorded in the ERP to Shopify as fulfillments (tracking number, carrier, buyer e-mail).
 * <ul>
 * <li>Enqueued in the transaction that records the shipment (a FULFILL job per shipment), so a shipment is never lost.</li>
 * <li>Never fulfils more than Shopify still has open: quantities are allocated against each fulfillment order line's
 * {@code remainingQuantity}, so a retried job after an unacknowledged success, or an order already fulfilled in the Shopify
 * admin, creates nothing twice.</li>
 * <li>Missing app permission (ACCESS_DENIED) fails without retry; the shipment shows FAILED and can be pushed again after the
 * store owner approves the new permission.</li>
 * </ul>
 */
@Component
class ShopifyFulfillmentPusher {

    private final ShopifyConnectionRepository connections;
    private final ShopifySync sync;
    private final ShipmentDirectory shipments;
    private final OrderLookup orders;
    private final SyncJobService jobs;

    ShopifyFulfillmentPusher(ShopifyConnectionRepository connections, ShopifySync sync, ShipmentDirectory shipments, OrderLookup orders,
            SyncJobService jobs) {
        this.connections = connections;
        this.sync = sync;
        this.shipments = shipments;
        this.orders = orders;
        this.jobs = jobs;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onShipment(ShipmentRecordedEvent e) {
        ShopifyConnection c = connections.findByCompanyIdAndStoreId(e.companyId(), e.storeId()).orElse(null);
        if (c == null || !c.hasToken()) {
            shipments.markStoreNotApplicable(e.companyId(), e.fulfillmentId());
            return;
        }
        jobs.enqueueFulfillment(e.companyId(), e.storeId(), e.fulfillmentId());
    }

    /** Runs a FULFILL job. Returns job stats; throws to fail / retry the job. */
    Map<String, Object> push(SyncJob job) {
        UUID companyId = job.getCompanyId();
        ShopifyConnection c = connections.findByCompanyIdAndStoreId(companyId, job.getStoreId()).orElse(null);
        if (c == null || !c.hasToken()) throw new ShopifyApiException("AUTH", false, "Store is not connected");
        ShipmentDirectory.Shipment s = shipments.find(companyId, job.getReferenceId()).orElse(null);
        if (s == null) return Map.of("skipped", "shipment deleted");
        OrderLookup.OrderSnapshot o = orders.find(companyId, s.orderId()).orElse(null);
        if (o == null || o.externalId() == null) {
            shipments.markStoreNotApplicable(companyId, s.id());
            return Map.of("skipped", "not a store order");
        }

        // what this shipment covers, by Shopify line item id
        Map<UUID, String> lineExternal = new HashMap<>();
        o.lines().forEach(l -> lineExternal.put(l.itemId(), l.externalId()));
        Map<String, Integer> wanted = new LinkedHashMap<>();
        for (ShipmentDirectory.Line l : s.lines()) {
            String ext = lineExternal.get(l.orderItemId());
            if (ext != null) wanted.merge(ext, l.quantity(), Integer::sum);
        }

        // allocate against what Shopify still has open
        JsonNode fos = sync.gql(c, ShopifyQueries.FULFILLMENT_ORDERS, Map.of("id", o.externalId())).path("order").path("fulfillmentOrders");
        List<Map<String, Object>> byFulfillmentOrder = new ArrayList<>();
        int units = 0;
        for (JsonNode fo : ShopifyMapper.nodes(fos)) {
            String status = fo.path("status").asString("");
            if (!"OPEN".equals(status) && !"IN_PROGRESS".equals(status)) continue;
            List<Map<String, Object>> lines = new ArrayList<>();
            for (JsonNode li : ShopifyMapper.nodes(fo.path("lineItems"))) {
                String ext = li.path("lineItem").path("id").asString(null);
                int need = wanted.getOrDefault(ext, 0);
                int take = Math.min(need, li.path("remainingQuantity").asInt(0));
                if (take <= 0) continue;
                lines.add(Map.of("id", li.path("id").asString(), "quantity", take));
                wanted.put(ext, need - take);
                units += take;
            }
            if (!lines.isEmpty()) byFulfillmentOrder.add(Map.of("fulfillmentOrderId", fo.path("id").asString(), "fulfillmentOrderLineItems", lines));
        }
        if (byFulfillmentOrder.isEmpty()) {
            // already fulfilled in Shopify (e.g. by hand, or a previous attempt that succeeded): nothing left to create
            shipments.markStoreSynced(companyId, s.id(), null);
            return Map.of("units", 0, "alreadyFulfilled", true);
        }

        Map<String, Object> input = new LinkedHashMap<>();
        input.put("lineItemsByFulfillmentOrder", byFulfillmentOrder);
        input.put("notifyCustomer", s.notifyCustomer());
        if (s.trackingNumber() != null || s.trackingCompany() != null || s.trackingUrl() != null) {
            Map<String, Object> tracking = new LinkedHashMap<>();
            if (s.trackingCompany() != null) tracking.put("company", s.trackingCompany());
            if (s.trackingNumber() != null) tracking.put("number", s.trackingNumber());
            if (s.trackingUrl() != null) tracking.put("url", s.trackingUrl());
            input.put("trackingInfo", tracking);
        }
        JsonNode r = sync.gql(c, ShopifyQueries.FULFILLMENT_CREATE, Map.of("fulfillment", input)).path("fulfillmentCreate");
        JsonNode errors = r.path("userErrors");
        if (!errors.isEmpty()) {
            throw new ShopifyApiException("USER_ERROR", false, "Shopify rejected the fulfillment: " + errors.get(0).path("message").asString(""));
        }
        String id = r.path("fulfillment").path("id").asString(null);
        shipments.markStoreSynced(companyId, s.id(), id);
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("units", units);
        stats.put("notifyCustomer", s.notifyCustomer());
        if (id != null) stats.put("fulfillmentId", id);
        return stats;
    }

    void failed(SyncJob job, String error) {
        shipments.markStoreFailed(job.getCompanyId(), job.getReferenceId(), error);
    }
}
