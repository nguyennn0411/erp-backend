package com.company.erp.modules.workflow.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.workflow.domain.Metric;
import com.company.erp.modules.workflow.domain.MetricLog;

public interface MetricLogRepository extends JpaRepository<MetricLog, UUID> {

    List<MetricLog> findByCompanyIdAndWeekStartGreaterThanEqual(UUID companyId, LocalDate from);

    Optional<MetricLog> findByCompanyIdAndMetricAndWeekStartAndUserId(UUID companyId, Metric metric, LocalDate weekStart, UUID userId);

    Optional<MetricLog> findByIdAndCompanyId(UUID id, UUID companyId);
}
