package com.company.erp.modules.procurement.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.procurement.domain.Supplier;

public interface SupplierRepository extends JpaRepository<Supplier, UUID> {

    Optional<Supplier> findByIdAndCompanyId(UUID id, UUID companyId);

    List<Supplier> findByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);

    @Query("select count(s) > 0 from Supplier s where s.companyId = :companyId and upper(s.code) = upper(:code) and s.id <> :exclude")
    boolean codeTaken(@Param("companyId") UUID companyId, @Param("code") String code, @Param("exclude") UUID exclude);

    @Query("""
            select s from Supplier s where s.companyId = :companyId
              and (:status is null or s.status = :status)
              and (:q is null or lower(s.name) like lower(concat('%', cast(:q as string), '%'))
                   or lower(s.code) like lower(concat('%', cast(:q as string), '%'))
                   or lower(coalesce(s.taxCode, '')) like lower(concat('%', cast(:q as string), '%')))
            """)
    Page<Supplier> search(@Param("companyId") UUID companyId, @Param("q") String q, @Param("status") Supplier.Status status,
            Pageable pageable);
}
