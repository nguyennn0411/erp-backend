package com.company.erp.modules.workflow.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.workflow.domain.C3Item;

public interface C3ItemRepository extends JpaRepository<C3Item, UUID> {

    List<C3Item> findByProductId(UUID productId);

    List<C3Item> findByProductIdIn(Collection<UUID> productIds);
}
