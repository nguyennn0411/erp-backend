package com.company.erp.modules.workflow.repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.workflow.domain.WorkflowTask;
import com.company.erp.modules.workflow.domain.Department;
import com.company.erp.modules.workflow.domain.TaskStatus;

public interface WorkflowTaskRepository extends JpaRepository<WorkflowTask, UUID> {

    Optional<WorkflowTask> findByIdAndCompanyId(UUID id, UUID companyId);

    List<WorkflowTask> findByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);

    List<WorkflowTask> findByCompanyIdAndProductIdOrderByNumberAsc(UUID companyId, UUID productId);

    List<WorkflowTask> findByCompanyIdAndDependsOnIdOrderByNumberAsc(UUID companyId, UUID dependsOnId);

    List<WorkflowTask> findByCompanyIdAndProductIdIn(UUID companyId, Collection<UUID> productIds);

    List<WorkflowTask> findByCompanyIdAndStatusIn(UUID companyId, Collection<TaskStatus> statuses);

    List<WorkflowTask> findByCompanyIdAndStatusAndCompletedOnGreaterThanEqual(UUID companyId, TaskStatus status, LocalDate since);

    List<WorkflowTask> findByCompanyIdAndExternalRefIn(UUID companyId, Collection<String> refs);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from WorkflowTask t where t.id = :id and t.companyId = :companyId")
    Optional<WorkflowTask> lock(@Param("id") UUID id, @Param("companyId") UUID companyId);

    @Query("""
            select t from WorkflowTask t where t.companyId = :companyId
              and t.status in :statuses
              and (:department is null or t.department = :department)
              and (:productId is null or t.productId = :productId)
              and (:personId is null or t.assigneeId = :personId)
              and (:overdue = false or t.deadline < :today)
              and (:q is null or lower(t.name) like lower(concat('%', cast(:q as string), '%'))
                   or lower(t.number) like lower(concat('%', cast(:q as string), '%')))
            order by t.deadline, t.priority, t.number
            """)
    List<WorkflowTask> board(@Param("companyId") UUID companyId, @Param("statuses") Collection<TaskStatus> statuses,
            @Param("department") Department department, @Param("productId") UUID productId, @Param("personId") UUID personId,
            @Param("overdue") boolean overdue, @Param("today") LocalDate today, @Param("q") String q, Pageable limit);
}
