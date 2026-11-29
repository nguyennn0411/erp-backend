package com.company.erp.modules.organization.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.organization.domain.Department;

public interface DepartmentRepository extends JpaRepository<Department, UUID> {

    Optional<Department> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByIdAndCompanyId(UUID id, UUID companyId);

    List<Department> findByCompanyIdOrderByNameAsc(UUID companyId);

    boolean existsByCompanyIdAndParentId(UUID companyId, UUID parentId);

    long countByCompanyId(UUID companyId);

    @Query("select count(d) > 0 from Department d where d.companyId = :companyId and lower(d.code) = lower(:code) and d.id <> :excludeId")
    boolean codeTaken(@Param("companyId") UUID companyId, @Param("code") String code, @Param("excludeId") UUID excludeId);

    @Query("""
            select d from Department d where d.companyId = :companyId
              and (:status is null or d.status = :status)
              and (:parentId is null or d.parentId = :parentId)
              and (:q is null or lower(d.name) like lower(concat('%', cast(:q as string), '%'))
                   or lower(d.code) like lower(concat('%', cast(:q as string), '%')))
            """)
    Page<Department> search(@Param("companyId") UUID companyId, @Param("q") String q,
            @Param("status") Department.Status status, @Param("parentId") UUID parentId, Pageable pageable);
}
