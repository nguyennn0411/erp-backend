package com.company.erp.modules.stores.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.stores.domain.Store;

public interface StoreRepository extends JpaRepository<Store, UUID> {

    Optional<Store> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByIdAndCompanyId(UUID id, UUID companyId);

    Optional<Store> findByShopDomain(String shopDomain);

    List<Store> findByCompanyIdOrderByNameAsc(UUID companyId);

    List<Store> findByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);

    @Query("select count(s) > 0 from Store s where s.companyId = :companyId and lower(s.code) = lower(:code) and s.id <> :excludeId")
    boolean codeTaken(@Param("companyId") UUID companyId, @Param("code") String code, @Param("excludeId") UUID excludeId);

    /** Connected, active stores with scheduled sync enabled (all tenants; used by the scheduler). */
    @Query("""
            select s from Store s where s.connectionStatus = com.company.erp.modules.stores.domain.Store.ConnectionStatus.CONNECTED
              and s.status = com.company.erp.modules.stores.domain.Store.Status.ACTIVE and s.syncEnabled = true
            """)
    List<Store> syncCandidates();
}
