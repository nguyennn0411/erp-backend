package com.company.erp.modules.sales;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Read API of the sales module for fulfillment (inventory). Caller is responsible for authorization. */
public interface OrderLookup {

    Optional<OrderSnapshot> find(UUID companyId, UUID orderId);

    record OrderSnapshot(UUID id, UUID storeId, String externalId, String name, String fulfillmentStatus, Instant cancelledAt,
            List<Line> lines) {
    }

    /** currentQuantity = ordered quantity minus removed / refunded units (what still has to ship). */
    record Line(UUID itemId, String externalId, UUID variantId, String title, String variantTitle, String sku, int currentQuantity) {
    }
}
