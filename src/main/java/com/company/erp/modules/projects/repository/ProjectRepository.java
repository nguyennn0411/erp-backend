package com.company.erp.modules.projects.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.projects.domain.Project;

public interface ProjectRepository extends JpaRepository<Project, UUID> {

    Optional<Project> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyIdAndCode(UUID companyId, String code);

    List<Project> findByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);

    long countByCompanyIdAndStatus(UUID companyId, Project.Status status);

    @Query("""
            select p from Project p where p.companyId = :companyId
              and (:restrict = false or p.id in :ids)
              and (:status is null or p.status = :status)
              and (:q is null or lower(p.name) like lower(concat('%', cast(:q as string), '%'))
                   or lower(p.code) like lower(concat('%', cast(:q as string), '%')))
            """)
    Page<Project> search(@Param("companyId") UUID companyId, @Param("q") String q, @Param("status") Project.Status status,
            @Param("restrict") boolean restrict, @Param("ids") Collection<UUID> ids, Pageable pageable);

    @org.springframework.transaction.annotation.Transactional
    @Query(value = "update projects set task_seq = task_seq + 1 where id = :id and company_id = :companyId returning task_seq",
            nativeQuery = true)
    Integer nextTaskNumber(@Param("companyId") UUID companyId, @Param("id") UUID id);

    @Modifying
    @Query(value = "update projects set task_total = :total, task_done = :done where id = :id and company_id = :companyId",
            nativeQuery = true)
    int updateTaskCounts(@Param("companyId") UUID companyId, @Param("id") UUID id, @Param("total") int total,
            @Param("done") int done);
}
