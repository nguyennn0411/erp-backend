package com.company.erp.modules.procurement.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.procurement.domain.PurchaseRequestLine;

public interface PurchaseRequestLineRepository extends JpaRepository<PurchaseRequestLine, UUID> {

    List<PurchaseRequestLine> findByRequestId(UUID requestId);

    List<PurchaseRequestLine> findByRequestIdIn(Collection<UUID> requestIds);

    @Modifying
    @Query("delete from PurchaseRequestLine l where l.requestId = :requestId")
    void deleteByRequestId(@Param("requestId") UUID requestId);
}
