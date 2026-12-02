package com.company.erp.modules.inventory.repository;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.inventory.domain.InventoryBalance;

public interface InventoryBalanceRepository extends JpaRepository<InventoryBalance, UUID> {

    /** Creates the zero row if missing; concurrent callers are serialized by the unique key. */
    @Modifying
    @Query(value = """
            INSERT INTO inventory_balances (id, company_id, warehouse_id, variant_id, on_hand, reserved, avg_cost, version,
                                            created_at, updated_at)
            VALUES (gen_random_uuid(), :companyId, :warehouseId, :variantId, 0, 0, 0, 0, now(), now())
            ON CONFLICT (warehouse_id, variant_id) DO NOTHING
            """, nativeQuery = true)
    int ensure(@Param("companyId") UUID companyId, @Param("warehouseId") UUID warehouseId, @Param("variantId") UUID variantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from InventoryBalance b where b.warehouseId = :warehouseId and b.variantId = :variantId")
    Optional<InventoryBalance> lock(@Param("warehouseId") UUID warehouseId, @Param("variantId") UUID variantId);

    Optional<InventoryBalance> findByWarehouseIdAndVariantId(UUID warehouseId, UUID variantId);

    List<InventoryBalance> findByCompanyIdAndVariantIdIn(UUID companyId, Collection<UUID> variantIds);

    List<InventoryBalance> findByWarehouseIdAndVariantIdIn(UUID warehouseId, Collection<UUID> variantIds);

    boolean existsByWarehouseIdAndOnHandNot(UUID warehouseId, int onHand);

    @Query("""
            select b from InventoryBalance b where b.companyId = :companyId
              and (:allWarehouses = true or b.warehouseId in :warehouseIds)
              and (:warehouseId is null or b.warehouseId = :warehouseId)
              and (:variantFilter = false or b.variantId in :variantIds)
              and (:lowOnly = false or (b.reorderPoint is not null and b.onHand - b.reserved <= b.reorderPoint))
              and (:nonZero = false or b.onHand <> 0 or b.reserved <> 0 or b.reorderPoint is not null)
            """)
    Page<InventoryBalance> search(@Param("companyId") UUID companyId, @Param("allWarehouses") boolean allWarehouses,
            @Param("warehouseIds") Collection<UUID> warehouseIds, @Param("warehouseId") UUID warehouseId,
            @Param("variantFilter") boolean variantFilter, @Param("variantIds") Collection<UUID> variantIds,
            @Param("lowOnly") boolean lowOnly, @Param("nonZero") boolean nonZero, Pageable pageable);

    @Query("""
            select b.warehouseId as warehouseId, count(b) as skus, coalesce(sum(b.onHand), 0) as units,
                   coalesce(sum(case when b.onHand > 0 then b.onHand * b.avgCost else 0 end), 0) as stockValue,
                   coalesce(sum(case when b.reorderPoint is not null and b.onHand - b.reserved <= b.reorderPoint then 1 else 0 end), 0)
                       as lowStock
            from InventoryBalance b where b.companyId = :companyId group by b.warehouseId
            """)
    List<WarehouseValuation> valuation(@Param("companyId") UUID companyId);

    interface WarehouseValuation {
        UUID getWarehouseId();

        Long getSkus();

        Long getUnits();

        BigDecimal getStockValue();

        Long getLowStock();
    }
}
