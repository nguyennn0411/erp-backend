package com.company.erp.modules.sales;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Sales figures from synced orders (dashboard, store analytics). Cancelled orders are excluded. */
public interface SalesStatistics {

    List<StoreSales> byStore(UUID companyId, Instant from, Instant to);

    record StoreSales(UUID storeId, String currency, long orders, BigDecimal revenue, BigDecimal refunded, long refundedOrders,
            BigDecimal averageOrderValue, double refundRate) {
    }
}
