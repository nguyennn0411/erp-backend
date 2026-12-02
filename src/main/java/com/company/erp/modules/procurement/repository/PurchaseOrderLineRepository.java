package com.company.erp.modules.procurement.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.procurement.domain.PurchaseOrderLine;

public interface PurchaseOrderLineRepository extends JpaRepository<PurchaseOrderLine, UUID> {

    List<PurchaseOrderLine> findByOrderId(UUID orderId);

    @Modifying
    @Query("delete from PurchaseOrderLine l where l.orderId = :orderId")
    void deleteByOrderId(@Param("orderId") UUID orderId);
}
