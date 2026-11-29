package com.company.erp.modules.payroll.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.payroll.domain.PayrollLine;

public interface PayrollLineRepository extends JpaRepository<PayrollLine, UUID> {

    List<PayrollLine> findByCompanyIdAndRunIdOrderByEmployeeCodeAsc(UUID companyId, UUID runId);

    Optional<PayrollLine> findByIdAndCompanyIdAndRunId(UUID id, UUID companyId, UUID runId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PayrollLine l where l.companyId = :companyId and l.runId = :runId")
    int deleteRunLines(@Param("companyId") UUID companyId, @Param("runId") UUID runId);

    /** Payslips of one employee in approved or paid runs. */
    @Query("""
            select l from PayrollLine l, PayrollRun r where r.id = l.runId and r.companyId = l.companyId
              and l.companyId = :companyId and l.employeeId = :employeeId and r.status in ('APPROVED', 'PAID')
            order by r.periodStart desc
            """)
    List<PayrollLine> payslips(@Param("companyId") UUID companyId, @Param("employeeId") UUID employeeId);
}
