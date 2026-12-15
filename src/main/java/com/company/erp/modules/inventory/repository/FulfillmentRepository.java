package com.company.erp.modules.inventory.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.inventory.domain.Fulfillment;

public interface FulfillmentRepository extends JpaRepository<Fulfillment, UUID> {

    List<Fulfillment> findByCompanyIdAndOrderIdOrderByCreatedAtAsc(UUID companyId, UUID orderId);

    java.util.Optional<Fulfillment> findByCompanyIdAndRequestId(UUID companyId, String requestId);

    java.util.Optional<Fulfillment> findByIdAndCompanyId(UUID id, UUID companyId);
}
