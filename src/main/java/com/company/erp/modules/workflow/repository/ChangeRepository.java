package com.company.erp.modules.workflow.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.workflow.domain.Change;

public interface ChangeRepository extends JpaRepository<Change, UUID> {

    Optional<Change> findByIdAndCompanyId(UUID id, UUID companyId);

    @Query("""
            select c from Change c where c.companyId = :companyId and (:productId is null or c.productId = :productId)
            order by c.createdAt desc, c.number desc
            """)
    List<Change> search(@Param("companyId") UUID companyId, @Param("productId") UUID productId, Pageable limit);

    /** Approved critical changes somebody still has to carry through. */
    @Query("""
            select c.number from Change c where c.productId = :productId and c.liveImpact = true and c.status = com.company.erp.modules.workflow.domain.ChangeStatus.APPROVED
              and exists (select 1 from ChangeParty p join WorkflowTask t on t.id = p.taskId where p.changeId = c.id
                and t.status not in (com.company.erp.modules.workflow.domain.TaskStatus.APPROVED, com.company.erp.modules.workflow.domain.TaskStatus.DONE,
                  com.company.erp.modules.workflow.domain.TaskStatus.CANCELLED))
            order by c.number
            """)
    List<String> unfinishedCritical(@Param("productId") UUID productId);
}
