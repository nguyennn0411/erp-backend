package com.company.erp.modules.payroll.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.payroll.domain.Compensation;

public interface CompensationRepository extends JpaRepository<Compensation, UUID> {

    Optional<Compensation> findByCompanyIdAndEmployeeId(UUID companyId, UUID employeeId);

    List<Compensation> findByCompanyIdAndEmployeeIdIn(UUID companyId, Collection<UUID> employeeIds);
}
