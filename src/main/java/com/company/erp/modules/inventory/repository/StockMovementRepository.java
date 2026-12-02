package com.company.erp.modules.inventory.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.inventory.domain.StockMovement;

public interface StockMovementRepository extends JpaRepository<StockMovement, UUID> {

    boolean existsByCompanyIdAndIdempotencyKey(UUID companyId, String idempotencyKey);

    List<StockMovement> findByDocumentIdOrderByOccurredAtAsc(UUID documentId);

    @Query("""
            select m from StockMovement m where m.companyId = :companyId
              and (:allWarehouses = true or m.warehouseId in :warehouseIds)
              and (:warehouseId is null or m.warehouseId = :warehouseId)
              and (:variantId is null or m.variantId = :variantId)
              and (:type is null or m.type = :type)
              and m.occurredAt >= :from and m.occurredAt < :to
            """)
    Page<StockMovement> search(@Param("companyId") UUID companyId, @Param("allWarehouses") boolean allWarehouses,
            @Param("warehouseIds") Collection<UUID> warehouseIds, @Param("warehouseId") UUID warehouseId,
            @Param("variantId") UUID variantId, @Param("type") StockMovement.Type type, @Param("from") Instant from,
            @Param("to") Instant to, Pageable pageable);
}
