package com.company.erp.modules.workflow.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.workflow.domain.QcLog;
import com.company.erp.modules.workflow.domain.QcLevel;

public interface QcLogRepository extends JpaRepository<QcLog, UUID> {

    List<QcLog> findByTaskIdOrderByCreatedAtAsc(UUID taskId);

    int countByTaskIdAndLevel(UUID taskId, QcLevel level);

    Page<QcLog> findByCompanyId(UUID companyId, Pageable pageable);
}
