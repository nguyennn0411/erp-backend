package com.company.erp.modules.inventory.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.inventory.domain.StockDocumentLine;

public interface StockDocumentLineRepository extends JpaRepository<StockDocumentLine, UUID> {

    List<StockDocumentLine> findByDocumentId(UUID documentId);
}
