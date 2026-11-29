package com.company.erp.modules.payroll.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.payroll.domain.PayrollPolicy;

public interface PayrollPolicyRepository extends JpaRepository<PayrollPolicy, UUID> {

    Optional<PayrollPolicy> findByCompanyId(UUID companyId);
}
