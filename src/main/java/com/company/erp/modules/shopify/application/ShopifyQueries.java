package com.company.erp.modules.shopify.application;

/**
 * GraphQL documents for Admin API 2026-10. Connection sizes keep each query well below the 1000-point
 * single-query limit (products 50 × variants 100, orders 25 × line items 50, customers 100).
 * Deprecated fields are avoided (Customer.email/phone → defaultEmailAddress/defaultPhoneNumber,
 * LineItem.originalUnitPrice → originalUnitPriceSet, Order.totalPrice → currentTotalPriceSet).
 */
final class ShopifyQueries {

    private ShopifyQueries() {
    }

    static final String SHOP = "query { shop { name currencyCode ianaTimezone myshopifyDomain } }";

    private static final String PRODUCT_FIELDS = """
            id title handle status vendor productType descriptionHtml updatedAt
            variants(first: 100) { nodes { id sku title price inventoryQuantity updatedAt } }
            """;

    private static final String CUSTOMER_FIELDS = """
            id firstName lastName defaultEmailAddress { emailAddress } defaultPhoneNumber { phoneNumber }
            numberOfOrders amountSpent { amount currencyCode } updatedAt
            """;

    private static final String ORDER_FIELDS = """
            id name email createdAt updatedAt cancelledAt closedAt displayFinancialStatus displayFulfillmentStatus
            currentTotalPriceSet { shopMoney { amount currencyCode } }
            totalRefundedSet { shopMoney { amount currencyCode } }
            note
            shippingAddress { name company phone address1 address2 city province zip country countryCodeV2 }
            shippingLine { title }
            customer { %s }
            lineItems(first: 50) { nodes { id title variantTitle sku quantity currentQuantity
              originalUnitPriceSet { shopMoney { amount } } variant { id } customAttributes { key value } } }
            """.formatted(CUSTOMER_FIELDS);

    static final String PRODUCTS = """
            query Products($first: Int!, $after: String, $query: String) {
              products(first: $first, after: $after, query: $query, sortKey: UPDATED_AT) {
                pageInfo { hasNextPage endCursor }
                nodes { %s }
              }
            }
            """.formatted(PRODUCT_FIELDS);

    static final String CUSTOMERS = """
            query Customers($first: Int!, $after: String, $query: String) {
              customers(first: $first, after: $after, query: $query, sortKey: UPDATED_AT) {
                pageInfo { hasNextPage endCursor }
                nodes { %s }
              }
            }
            """.formatted(CUSTOMER_FIELDS);

    static final String ORDERS = """
            query Orders($first: Int!, $after: String, $query: String) {
              orders(first: $first, after: $after, query: $query, sortKey: UPDATED_AT) {
                pageInfo { hasNextPage endCursor }
                nodes { %s }
              }
            }
            """.formatted(ORDER_FIELDS);

    static final String PRODUCT = "query Product($id: ID!) { product(id: $id) { %s } }".formatted(PRODUCT_FIELDS);
    static final String CUSTOMER = "query Customer($id: ID!) { customer(id: $id) { %s } }".formatted(CUSTOMER_FIELDS);
    static final String ORDER = "query Order($id: ID!) { order(id: $id) { %s } }".formatted(ORDER_FIELDS);

    /** Open work of an order at merchant-managed locations (needs read_merchant_managed_fulfillment_orders). */
    static final String FULFILLMENT_ORDERS = """
            query FulfillmentOrders($id: ID!) {
              order(id: $id) {
                fulfillmentOrders(first: 20) {
                  nodes { id status lineItems(first: 100) { nodes { id remainingQuantity lineItem { id } } } }
                }
              }
            }
            """;

    /** Creates a fulfillment (needs write_merchant_managed_fulfillment_orders); the store e-mails the buyer if notifyCustomer. */
    static final String FULFILLMENT_CREATE = """
            mutation FulfillmentCreate($fulfillment: FulfillmentInput!) {
              fulfillmentCreate(fulfillment: $fulfillment) {
                fulfillment { id status }
                userErrors { field message }
              }
            }
            """;

    static final String WEBHOOK_CREATE = """
            mutation WebhookCreate($topic: WebhookSubscriptionTopic!, $webhookSubscription: WebhookSubscriptionInput!) {
              webhookSubscriptionCreate(topic: $topic, webhookSubscription: $webhookSubscription) {
                webhookSubscription { id topic }
                userErrors { field message }
              }
            }
            """;

    /** Topics registered per shop (GraphQL enum names; deliveries arrive as e.g. products/update). */
    static final String[] WEBHOOK_TOPICS = {"PRODUCTS_CREATE", "PRODUCTS_UPDATE", "PRODUCTS_DELETE", "ORDERS_CREATE",
            "ORDERS_UPDATED", "CUSTOMERS_CREATE", "CUSTOMERS_UPDATE", "APP_UNINSTALLED"};
}
