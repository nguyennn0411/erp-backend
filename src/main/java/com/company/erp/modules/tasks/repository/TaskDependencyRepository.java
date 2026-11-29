package com.company.erp.modules.tasks.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.tasks.domain.TaskDependency;

public interface TaskDependencyRepository extends JpaRepository<TaskDependency, TaskDependency.Key> {

    List<TaskDependency> findByTaskId(UUID taskId);

    List<TaskDependency> findByDependsOnId(UUID dependsOnId);

    /** All dependency edges inside a project (for cycle detection). */
    @Query("select d from TaskDependency d, Task t where t.id = d.taskId and t.projectId = :projectId")
    List<TaskDependency> inProject(@Param("projectId") UUID projectId);
}
