package com.company.erp.modules.sales.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.sales.domain.SalesOrder;

public interface OrderRepository extends JpaRepository<SalesOrder, UUID> {

    Optional<SalesOrder> findByIdAndCompanyId(UUID id, UUID companyId);

    Optional<SalesOrder> findByStoreIdAndExternalId(UUID storeId, String externalId);

    @Query("""
            select o from SalesOrder o where o.companyId = :companyId
              and (:restrict = false or o.storeId in :storeIds)
              and (:storeId is null or o.storeId = :storeId)
              and (:customerId is null or o.customerId = :customerId)
              and (:financialStatus is null or o.financialStatus = :financialStatus)
              and (:fulfillmentStatus is null or o.fulfillmentStatus = :fulfillmentStatus)
              and o.placedAt >= :from and o.placedAt < :to
              and (:q is null or lower(o.name) like lower(concat('%', cast(:q as string), '%'))
                   or lower(coalesce(o.email, '')) like lower(concat('%', cast(:q as string), '%')))
            """)
    Page<SalesOrder> search(@Param("companyId") UUID companyId, @Param("restrict") boolean restrict,
            @Param("storeIds") Collection<UUID> storeIds, @Param("storeId") UUID storeId, @Param("customerId") UUID customerId,
            @Param("financialStatus") String financialStatus, @Param("fulfillmentStatus") String fulfillmentStatus,
            @Param("from") Instant from, @Param("to") Instant to, @Param("q") String q, Pageable pageable);

    interface StoreStats {
        UUID getStoreId();

        String getCurrency();

        long getOrders();

        BigDecimal getRevenue();

        BigDecimal getRefunded();

        long getRefundedOrders();
    }

    @Query(value = """
            select store_id as storeId, currency, count(*) as orders, coalesce(sum(total_price), 0) as revenue,
                   coalesce(sum(total_refunded), 0) as refunded, count(*) filter (where total_refunded > 0) as refundedOrders
            from orders where company_id = :companyId and placed_at >= :from and placed_at < :to and cancelled_at is null
            group by store_id, currency
            """, nativeQuery = true)
    List<StoreStats> stats(@Param("companyId") UUID companyId, @Param("from") Instant from, @Param("to") Instant to);

    @Modifying
    @Query("""
            update SalesOrder o set o.email = null, o.shippingName = null, o.shippingPhone = null, o.shippingAddress = null, o.note = null
            where o.companyId = :companyId and o.storeId = :storeId and o.customerId = :customerId""")
    int redactEmails(@Param("companyId") UUID companyId, @Param("storeId") UUID storeId, @Param("customerId") UUID customerId);

    @Modifying
    @Query("""
            update SalesOrder o set o.email = null, o.shippingName = null, o.shippingPhone = null, o.shippingAddress = null, o.note = null
            where o.companyId = :companyId and o.storeId = :storeId""")
    int redactStoreEmails(@Param("companyId") UUID companyId, @Param("storeId") UUID storeId);

    /** Line properties can hold names (personalisation): cleared together with the order's personal data. */
    @Modifying
    @Query(value = """
            UPDATE order_items SET custom_attributes = '[]' WHERE order_id IN (SELECT id FROM orders
             WHERE company_id = :companyId AND store_id = :storeId AND (CAST(:customerId AS uuid) IS NULL OR customer_id = :customerId))
            """, nativeQuery = true)
    int redactItemAttributes(@Param("companyId") UUID companyId, @Param("storeId") UUID storeId, @Param("customerId") UUID customerId);

    long countByStoreId(UUID storeId);

    List<SalesOrder> findByCompanyIdAndIdIn(UUID companyId, java.util.Collection<UUID> ids);
}
