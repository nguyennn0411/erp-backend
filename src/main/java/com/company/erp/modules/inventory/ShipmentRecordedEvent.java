package com.company.erp.modules.inventory;

import java.util.UUID;

/**
 * Published synchronously inside the transaction that records a shipment (or asks to push it again), so a store integration
 * can enqueue the push atomically with it.
 */
public record ShipmentRecordedEvent(UUID companyId, UUID fulfillmentId, UUID orderId, UUID storeId) {
}
