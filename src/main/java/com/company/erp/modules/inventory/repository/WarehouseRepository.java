package com.company.erp.modules.inventory.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.inventory.domain.Warehouse;

public interface WarehouseRepository extends JpaRepository<Warehouse, UUID> {

    Optional<Warehouse> findByIdAndCompanyId(UUID id, UUID companyId);

    List<Warehouse> findByCompanyIdOrderByCodeAsc(UUID companyId);

    List<Warehouse> findByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);

    boolean existsByIdAndCompanyId(UUID id, UUID companyId);

    @Query("select count(w) > 0 from Warehouse w where w.companyId = :companyId and upper(w.code) = upper(:code) and w.id <> :exclude")
    boolean codeTaken(@Param("companyId") UUID companyId, @Param("code") String code, @Param("exclude") UUID exclude);
}
