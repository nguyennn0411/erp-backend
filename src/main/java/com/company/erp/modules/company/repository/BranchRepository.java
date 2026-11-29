package com.company.erp.modules.company.repository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.company.domain.Branch;

/** Every query is constrained by company id (tenant isolation). */
public interface BranchRepository extends JpaRepository<Branch, UUID> {

    Optional<Branch> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByIdAndCompanyId(UUID id, UUID companyId);

    @Query("select count(b) > 0 from Branch b where b.companyId = :companyId and lower(b.code) = lower(:code) and b.id <> :excludeId")
    boolean codeTaken(@Param("companyId") UUID companyId, @Param("code") String code, @Param("excludeId") UUID excludeId);

    @Query("""
            select b from Branch b where b.companyId = :companyId
              and (:restrict = false or b.id in :ids)
              and (:status is null or b.status = :status)
              and (:q is null or lower(b.name) like lower(concat('%', cast(:q as string), '%'))
                   or lower(b.code) like lower(concat('%', cast(:q as string), '%')))
            """)
    Page<Branch> search(@Param("companyId") UUID companyId, @Param("q") String q, @Param("status") Branch.Status status,
            @Param("restrict") boolean restrict, @Param("ids") Collection<UUID> ids, Pageable pageable);

    long countByCompanyId(UUID companyId);

    long countByCompanyIdAndStatus(UUID companyId, Branch.Status status);
}
