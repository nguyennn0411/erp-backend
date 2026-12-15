package com.company.erp.modules.workflow.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.workflow.domain.C2Item;

public interface C2ItemRepository extends JpaRepository<C2Item, UUID> {

    List<C2Item> findByProductIdOrderByItemNo(UUID productId);

    List<C2Item> findByProductIdIn(Collection<UUID> productIds);
}
