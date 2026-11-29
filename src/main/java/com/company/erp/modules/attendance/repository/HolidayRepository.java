package com.company.erp.modules.attendance.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.attendance.domain.Holiday;

public interface HolidayRepository extends JpaRepository<Holiday, UUID> {

    List<Holiday> findByCompanyIdAndDateBetweenOrderByDateAsc(UUID companyId, LocalDate from, LocalDate to);

    Optional<Holiday> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyIdAndDate(UUID companyId, LocalDate date);
}
