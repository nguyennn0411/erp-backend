package com.company.erp.modules.procurement.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.procurement.domain.PurchasePayment;

public interface PurchasePaymentRepository extends JpaRepository<PurchasePayment, UUID> {

    List<PurchasePayment> findByOrderIdOrderByPaidOnAscCreatedAtAsc(UUID orderId);
}
