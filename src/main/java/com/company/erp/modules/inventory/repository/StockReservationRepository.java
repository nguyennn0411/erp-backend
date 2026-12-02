package com.company.erp.modules.inventory.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.inventory.domain.StockReservation;

public interface StockReservationRepository extends JpaRepository<StockReservation, UUID> {

    List<StockReservation> findByCompanyIdAndOrderId(UUID companyId, UUID orderId);

    List<StockReservation> findByCompanyIdAndOrderIdAndStatus(UUID companyId, UUID orderId, StockReservation.Status status);
}
