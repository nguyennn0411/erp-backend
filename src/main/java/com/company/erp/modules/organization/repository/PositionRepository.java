package com.company.erp.modules.organization.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.organization.domain.Position;

public interface PositionRepository extends JpaRepository<Position, UUID> {

    Optional<Position> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByIdAndCompanyId(UUID id, UUID companyId);

    List<Position> findByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);

    @Query("select count(p) > 0 from Position p where p.companyId = :companyId and lower(p.code) = lower(:code) and p.id <> :excludeId")
    boolean codeTaken(@Param("companyId") UUID companyId, @Param("code") String code, @Param("excludeId") UUID excludeId);

    @Query("""
            select p from Position p where p.companyId = :companyId
              and (:status is null or p.status = :status)
              and (:departmentId is null or p.departmentId = :departmentId)
              and (:q is null or lower(p.name) like lower(concat('%', cast(:q as string), '%'))
                   or lower(p.code) like lower(concat('%', cast(:q as string), '%')))
            """)
    Page<Position> search(@Param("companyId") UUID companyId, @Param("q") String q, @Param("status") Position.Status status,
            @Param("departmentId") UUID departmentId, Pageable pageable);
}
