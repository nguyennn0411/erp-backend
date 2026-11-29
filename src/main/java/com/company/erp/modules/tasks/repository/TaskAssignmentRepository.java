package com.company.erp.modules.tasks.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.tasks.domain.TaskAssignment;

public interface TaskAssignmentRepository extends JpaRepository<TaskAssignment, TaskAssignment.Key> {

    List<TaskAssignment> findByCompanyIdAndTaskIdIn(UUID companyId, Collection<UUID> taskIds);

    List<TaskAssignment> findByCompanyIdAndTaskId(UUID companyId, UUID taskId);

    @Modifying(flushAutomatically = true)
    @Query("delete from TaskAssignment a where a.companyId = :companyId and a.taskId = :taskId")
    int deleteForTask(@Param("companyId") UUID companyId, @Param("taskId") UUID taskId);
}
