package com.company.erp.modules.procurement.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.procurement.domain.PurchaseReceipt;

public interface PurchaseReceiptRepository extends JpaRepository<PurchaseReceipt, UUID> {

    List<PurchaseReceipt> findByOrderIdOrderByReceivedAtAsc(UUID orderId);

    Optional<PurchaseReceipt> findByCompanyIdAndRequestId(UUID companyId, String requestId);
}
