package com.company.erp.modules.workflow.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import com.company.erp.modules.workflow.domain.Issue;
import com.company.erp.modules.workflow.domain.IssueStatus;
import com.company.erp.modules.workflow.domain.Severity;

public interface IssueRepository extends JpaRepository<Issue, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Issue i where i.id = :id and i.companyId = :companyId")
    Optional<Issue> lock(@Param("id") UUID id, @Param("companyId") UUID companyId);

    Optional<Issue> findByIdAndCompanyId(UUID id, UUID companyId);

    List<Issue> findByCompanyIdAndSeverity(UUID companyId, Severity severity);

    List<Issue> findByTaskIdAndStatusInAndSeverityIn(UUID taskId, Collection<IssueStatus> statuses, Collection<Severity> severities);

    @Query("""
            select i from Issue i where i.companyId = :companyId and i.status in :statuses
              and (:taskId is null or i.taskId = :taskId)
              and (:personId is null or i.ownerId = :personId or i.recheckBy = :personId)
            order by i.dueDate, i.number
            """)
    List<Issue> search(@Param("companyId") UUID companyId, @Param("statuses") Collection<IssueStatus> statuses, @Param("taskId") UUID taskId,
            @Param("personId") UUID personId, Pageable limit);

    @Query("""
            select i.number from Issue i, WorkflowTask t where t.id = i.taskId and t.productId = :productId and i.severity = :severity
              and i.status in :statuses order by i.number
            """)
    List<String> numbersOfProduct(@Param("productId") UUID productId, @Param("severity") Severity severity,
            @Param("statuses") Collection<IssueStatus> statuses);
}
