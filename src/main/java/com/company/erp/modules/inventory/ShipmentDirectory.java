package com.company.erp.modules.inventory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public API of the inventory module for store integrations: read a recorded shipment and report the result of pushing it
 * to the store. System calls with an explicit company.
 */
public interface ShipmentDirectory {

    Optional<Shipment> find(UUID companyId, UUID fulfillmentId);

    void markStoreSynced(UUID companyId, UUID fulfillmentId, String externalFulfillmentId);

    void markStoreFailed(UUID companyId, UUID fulfillmentId, String error);

    /** The order's store is not connected: nothing will be pushed. */
    void markStoreNotApplicable(UUID companyId, UUID fulfillmentId);

    record Shipment(UUID id, UUID orderId, String number, String trackingCompany, String trackingNumber, String trackingUrl,
            boolean notifyCustomer, List<Line> lines) {
    }

    record Line(UUID orderItemId, int quantity) {
    }
}
