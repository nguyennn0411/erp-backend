package com.company.erp.modules.workflow.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.workflow.domain.TaskEvent;

public interface TaskEventRepository extends JpaRepository<TaskEvent, Long> {

    List<TaskEvent> findByTaskIdInOrderByIdAsc(Collection<UUID> taskIds);

    @Query("select distinct e.taskId from TaskEvent e where e.companyId = :companyId and e.at >= :since")
    List<UUID> tasksSince(@Param("companyId") UUID companyId, @Param("since") Instant since);
}
