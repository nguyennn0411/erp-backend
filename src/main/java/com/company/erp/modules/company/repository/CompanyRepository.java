package com.company.erp.modules.company.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.company.domain.Company;

public interface CompanyRepository extends JpaRepository<Company, UUID> {

    @Query("select count(c) > 0 from Company c where lower(c.code) = lower(:code)")
    boolean existsByCodeIgnoreCase(@Param("code") String code);

    List<Company> findByStatusOrderByName(Company.Status status);
}
