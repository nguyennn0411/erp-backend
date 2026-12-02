package com.company.erp.modules.procurement.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.procurement.domain.PurchaseOrder;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, UUID> {

    Optional<PurchaseOrder> findByIdAndCompanyId(UUID id, UUID companyId);

    /** Serializes receipts / payments on one order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PurchaseOrder o where o.id = :id and o.companyId = :companyId")
    Optional<PurchaseOrder> lock(@Param("id") UUID id, @Param("companyId") UUID companyId);

    boolean existsByCompanyIdAndSupplierId(UUID companyId, UUID supplierId);

    @Query("""
            select o from PurchaseOrder o where o.companyId = :companyId
              and (:supplierId is null or o.supplierId = :supplierId)
              and (:warehouseId is null or o.warehouseId = :warehouseId)
              and (:status is null or o.status = :status)
              and (:paymentStatus is null or o.paymentStatus = :paymentStatus)
              and (:q is null or lower(o.number) like lower(concat('%', cast(:q as string), '%')))
            """)
    Page<PurchaseOrder> search(@Param("companyId") UUID companyId, @Param("supplierId") UUID supplierId,
            @Param("warehouseId") UUID warehouseId, @Param("status") PurchaseOrder.Status status,
            @Param("paymentStatus") PurchaseOrder.PaymentStatus paymentStatus, @Param("q") String q, Pageable pageable);

    @Query("select o.status as status, count(o) as count from PurchaseOrder o where o.companyId = :companyId group by o.status")
    List<StatusCount> statusCounts(@Param("companyId") UUID companyId);

    /** Outstanding payables per currency (ordered, not cancelled / completed). */
    @Query("""
            select o.currency as currency, count(o) as orders, sum(o.total - o.paidAmount) as amount
            from PurchaseOrder o where o.companyId = :companyId
              and o.status in (com.company.erp.modules.procurement.domain.PurchaseOrder.Status.ORDERED,
                               com.company.erp.modules.procurement.domain.PurchaseOrder.Status.PARTIALLY_RECEIVED,
                               com.company.erp.modules.procurement.domain.PurchaseOrder.Status.RECEIVED)
              and o.total > o.paidAmount
            group by o.currency
            """)
    List<CurrencyAmount> payables(@Param("companyId") UUID companyId);

    /** Spend per supplier and currency for orders placed in the window. */
    @Query("""
            select o.supplierId as supplierId, o.currency as currency, count(o) as orders, sum(o.total) as amount
            from PurchaseOrder o where o.companyId = :companyId and o.orderedAt >= :from
              and o.status <> com.company.erp.modules.procurement.domain.PurchaseOrder.Status.CANCELLED
            group by o.supplierId, o.currency order by sum(o.total) desc
            """)
    List<SupplierSpend> spend(@Param("companyId") UUID companyId, @Param("from") Instant from, Pageable pageable);

    interface StatusCount {
        PurchaseOrder.Status getStatus();

        Long getCount();
    }

    interface CurrencyAmount {
        String getCurrency();

        Long getOrders();

        BigDecimal getAmount();
    }

    interface SupplierSpend {
        UUID getSupplierId();

        String getCurrency();

        Long getOrders();

        BigDecimal getAmount();
    }
}
