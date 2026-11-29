package com.company.erp.modules.kpi.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.kpi.domain.KpiCheckIn;

public interface KpiCheckInRepository extends JpaRepository<KpiCheckIn, UUID> {

    List<KpiCheckIn> findByCompanyIdAndGoalIdOrderByCreatedAtDesc(UUID companyId, UUID goalId);
}
