package com.company.erp.modules.sales;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Public API of the sales module for store integrations (system context, explicit company). */
public interface SalesImport {

    /**
     * Upserts an order (idempotent by store + external id). An older payload than the stored one
     * (out-of-order delivery) is ignored. Returns true if the order was created.
     */
    boolean importOrder(UUID companyId, UUID storeId, UUID customerId, OrderData order);

    int redactCustomerEmails(UUID companyId, UUID storeId, UUID customerId);

    int redactStoreEmails(UUID companyId, UUID storeId);

    long orderCount(UUID storeId);

    record OrderData(String externalId, String name, String email, String financialStatus, String fulfillmentStatus,
            String currency, BigDecimal totalPrice, BigDecimal totalRefunded, Instant placedAt, Instant cancelledAt,
            Instant closedAt, Instant updatedAt, List<ItemData> items) {
    }

    record ItemData(String externalId, String title, String variantTitle, String sku, int quantity, int currentQuantity,
            BigDecimal unitPrice, String externalVariantId) {
    }
}
