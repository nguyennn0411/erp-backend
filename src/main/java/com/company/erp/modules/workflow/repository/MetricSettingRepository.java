package com.company.erp.modules.workflow.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.workflow.domain.Metric;
import com.company.erp.modules.workflow.domain.MetricSetting;

public interface MetricSettingRepository extends JpaRepository<MetricSetting, UUID> {

    List<MetricSetting> findByCompanyId(UUID companyId);

    Optional<MetricSetting> findByCompanyIdAndMetric(UUID companyId, Metric metric);
}
