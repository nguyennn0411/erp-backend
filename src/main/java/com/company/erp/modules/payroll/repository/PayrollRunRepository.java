package com.company.erp.modules.payroll.repository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.payroll.domain.PayrollRun;

public interface PayrollRunRepository extends JpaRepository<PayrollRun, UUID> {

    Optional<PayrollRun> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyIdAndPeriodStartAndPeriodEnd(UUID companyId, LocalDate start, LocalDate end);

    @Query("select r from PayrollRun r where r.companyId = :companyId and (:status is null or r.status = :status)")
    Page<PayrollRun> search(@Param("companyId") UUID companyId, @Param("status") PayrollRun.Status status, Pageable pageable);

    long countByCompanyIdAndStatus(UUID companyId, PayrollRun.Status status);
}
