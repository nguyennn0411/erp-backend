package com.company.erp.modules.tasks.repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.tasks.domain.Task;

public interface TaskRepository extends JpaRepository<Task, UUID> {

    Optional<Task> findByIdAndCompanyId(UUID id, UUID companyId);

    List<Task> findByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);

    List<Task> findByCompanyIdAndParentIdOrderByNumberAsc(UUID companyId, UUID parentId);

    List<Task> findByCompanyIdAndParentIdIn(UUID companyId, Collection<UUID> parentIds);

    /** Top-level tasks of a project for the Kanban board. */
    @Query("select t from Task t where t.companyId = :companyId and t.projectId = :projectId and t.parentId is null order by t.position, t.number")
    List<Task> board(@Param("companyId") UUID companyId, @Param("projectId") UUID projectId);

    @Query("""
            select t from Task t where t.companyId = :companyId and t.projectId = :projectId and t.parentId is null
              and t.status = :status order by t.position, t.number
            """)
    List<Task> column(@Param("companyId") UUID companyId, @Param("projectId") UUID projectId, @Param("status") Task.Status status);

    @Query("select coalesce(max(t.position), -1) from Task t where t.projectId = :projectId and t.status = :status and t.parentId is null")
    int maxPosition(@Param("projectId") UUID projectId, @Param("status") Task.Status status);

    @Query("""
            select t from Task t where t.companyId = :companyId
              and (:restrict = false or t.projectId in :projectIds)
              and (:projectId is null or t.projectId = :projectId)
              and (:status is null or t.status = :status)
              and (:priority is null or t.priority = :priority)
              and (:openOnly = false or t.status not in ('DONE', 'CANCELLED'))
              and (:filterDue = false or t.dueDate <= :dueBefore)
              and (:assignee is null or exists (select 1 from TaskAssignment a where a.taskId = t.id and a.userId = :assignee))
              and (:topLevel = false or t.parentId is null)
              and (:q is null or lower(t.title) like lower(concat('%', cast(:q as string), '%')))
            """)
    Page<Task> search(@Param("companyId") UUID companyId, @Param("restrict") boolean restrict,
            @Param("projectIds") Collection<UUID> projectIds, @Param("projectId") UUID projectId,
            @Param("status") Task.Status status, @Param("priority") Task.Priority priority, @Param("openOnly") boolean openOnly,
            @Param("filterDue") boolean filterDue, @Param("dueBefore") LocalDate dueBefore, @Param("assignee") UUID assignee, @Param("topLevel") boolean topLevel,
            @Param("q") String q, Pageable pageable);

    @Query("select count(t) from Task t where t.companyId = :companyId and t.projectId = :projectId")
    int countInProject(@Param("companyId") UUID companyId, @Param("projectId") UUID projectId);

    @Query("select count(t) from Task t where t.companyId = :companyId and t.projectId = :projectId and t.status = 'DONE'")
    int countDoneInProject(@Param("companyId") UUID companyId, @Param("projectId") UUID projectId);

    @Query("""
            select count(t) from Task t where t.companyId = :companyId and t.status not in ('DONE', 'CANCELLED')
              and exists (select 1 from TaskAssignment a where a.taskId = t.id and a.userId = :userId)
            """)
    long countOpenAssigned(@Param("companyId") UUID companyId, @Param("userId") UUID userId);

    @Query("""
            select count(t) from Task t where t.companyId = :companyId and t.status not in ('DONE', 'CANCELLED')
              and exists (select 1 from TaskAssignment a where a.taskId = t.id and a.userId = :userId)
              and t.dueDate < :today
            """)
    long countOverdueAssigned(@Param("companyId") UUID companyId, @Param("userId") UUID userId, @Param("today") LocalDate today);
}
