package com.company.erp.modules.inventory.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.inventory.domain.FulfillmentLine;

public interface FulfillmentLineRepository extends JpaRepository<FulfillmentLine, UUID> {

    List<FulfillmentLine> findByFulfillmentIdIn(Collection<UUID> fulfillmentIds);

    List<FulfillmentLine> findByFulfillmentId(UUID fulfillmentId);
}
