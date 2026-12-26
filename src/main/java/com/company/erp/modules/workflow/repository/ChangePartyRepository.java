package com.company.erp.modules.workflow.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.workflow.domain.ChangeParty;

public interface ChangePartyRepository extends JpaRepository<ChangeParty, UUID> {

    List<ChangeParty> findByChangeIdIn(Collection<UUID> changeIds);
}
