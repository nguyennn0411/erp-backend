package com.company.erp.modules.kpi.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.kpi.domain.KpiGoal;

public interface KpiGoalRepository extends JpaRepository<KpiGoal, UUID> {

    Optional<KpiGoal> findByIdAndCompanyId(UUID id, UUID companyId);

    List<KpiGoal> findByCompanyIdAndEmployeeIdAndPeriodOrderByCreatedAtAsc(UUID companyId, UUID employeeId, String period);

    @Query("""
            select g from KpiGoal g where g.companyId = :companyId
              and (:period is null or g.period = :period)
              and (:employeeId is null or g.employeeId = :employeeId)
              and (:status is null or g.status = :status)
              and (:restrict = false or g.employeeId in :employeeIds)
            """)
    Page<KpiGoal> search(@Param("companyId") UUID companyId, @Param("period") String period, @Param("employeeId") UUID employeeId,
            @Param("status") KpiGoal.Status status, @Param("restrict") boolean restrict,
            @Param("employeeIds") Collection<UUID> employeeIds, Pageable pageable);

    @Query("select g from KpiGoal g where g.companyId = :companyId and g.period = :period and g.employeeId in :employeeIds")
    List<KpiGoal> forPeriod(@Param("companyId") UUID companyId, @Param("period") String period,
            @Param("employeeIds") Collection<UUID> employeeIds);
}
