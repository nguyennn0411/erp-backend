package com.company.erp.modules.sales;

import java.util.UUID;

/** Published (synchronously, inside the import transaction) when an order becomes cancelled. */
public record OrderCancelledEvent(UUID companyId, UUID orderId) {
}
