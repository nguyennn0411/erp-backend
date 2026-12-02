package com.company.erp.modules.inventory.repository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.inventory.domain.StockDocument;

public interface StockDocumentRepository extends JpaRepository<StockDocument, UUID> {

    Optional<StockDocument> findByIdAndCompanyId(UUID id, UUID companyId);

    Optional<StockDocument> findByCompanyIdAndRequestId(UUID companyId, String requestId);

    boolean existsByWarehouseIdOrTargetWarehouseId(UUID warehouseId, UUID targetWarehouseId);

    @Query("""
            select d from StockDocument d where d.companyId = :companyId
              and (:allWarehouses = true or d.warehouseId in :warehouseIds or d.targetWarehouseId in :warehouseIds)
              and (:warehouseId is null or d.warehouseId = :warehouseId or d.targetWarehouseId = :warehouseId)
              and (:type is null or d.type = :type)
              and (:status is null or d.status = :status)
            """)
    Page<StockDocument> search(@Param("companyId") UUID companyId, @Param("allWarehouses") boolean allWarehouses,
            @Param("warehouseIds") Collection<UUID> warehouseIds, @Param("warehouseId") UUID warehouseId,
            @Param("type") StockDocument.Type type, @Param("status") StockDocument.Status status, Pageable pageable);
}
