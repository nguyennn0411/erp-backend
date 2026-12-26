package com.company.erp.modules.workflow.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.workflow.domain.QcLog;
import com.company.erp.modules.workflow.domain.QcLevel;

public interface QcLogRepository extends JpaRepository<QcLog, UUID> {

    List<QcLog> findByTaskIdOrderByCreatedAtAsc(UUID taskId);

    List<QcLog> findByTaskIdInOrderByCreatedAtAsc(Collection<UUID> taskIds);

    @Query("select distinct l.taskId from QcLog l where l.companyId = :companyId and l.createdAt >= :since")
    List<UUID> tasksSince(@Param("companyId") UUID companyId, @Param("since") Instant since);

    int countByTaskIdAndLevel(UUID taskId, QcLevel level);

    Page<QcLog> findByCompanyId(UUID companyId, Pageable pageable);
}
