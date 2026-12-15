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

    /** Removes a customer's personal data from their orders (email, shipping name / phone / address, note, line properties). */
    int redactCustomerEmails(UUID companyId, UUID storeId, UUID customerId);

    /** Same as {@link #redactCustomerEmails} for every order of the store. */
    int redactStoreEmails(UUID companyId, UUID storeId);

    long orderCount(UUID storeId);

    /** {@code shipping} is null when the store has no address or the app may not read protected customer data. */
    record OrderData(String externalId, String name, String email, String financialStatus, String fulfillmentStatus,
            String currency, BigDecimal totalPrice, BigDecimal totalRefunded, Instant placedAt, Instant cancelledAt,
            Instant closedAt, Instant updatedAt, List<ItemData> items, String note, ShippingData shipping, String shippingMethod) {

        public OrderData(String externalId, String name, String email, String financialStatus, String fulfillmentStatus,
                String currency, BigDecimal totalPrice, BigDecimal totalRefunded, Instant placedAt, Instant cancelledAt,
                Instant closedAt, Instant updatedAt, List<ItemData> items) {
            this(externalId, name, email, financialStatus, fulfillmentStatus, currency, totalPrice, totalRefunded, placedAt,
                    cancelledAt, closedAt, updatedAt, items, null, null, null);
        }
    }

    /** Line item properties: personalisation entered by the buyer (e.g. embroidered name, fabric, size). */
    record ItemData(String externalId, String title, String variantTitle, String sku, int quantity, int currentQuantity,
            BigDecimal unitPrice, String externalVariantId, List<Attribute> attributes) {

        public ItemData(String externalId, String title, String variantTitle, String sku, int quantity, int currentQuantity,
                BigDecimal unitPrice, String externalVariantId) {
            this(externalId, title, variantTitle, sku, quantity, currentQuantity, unitPrice, externalVariantId, List.of());
        }
    }

    record Attribute(String key, String value) {
    }

    record ShippingData(String name, String company, String phone, String address1, String address2, String city,
            String province, String zip, String country, String countryCode) {
    }
}
