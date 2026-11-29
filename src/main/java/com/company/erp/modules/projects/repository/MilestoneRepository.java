package com.company.erp.modules.projects.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.projects.domain.Milestone;

public interface MilestoneRepository extends JpaRepository<Milestone, UUID> {

    List<Milestone> findByCompanyIdAndProjectIdOrderByDueDateAsc(UUID companyId, UUID projectId);

    Optional<Milestone> findByIdAndCompanyIdAndProjectId(UUID id, UUID companyId, UUID projectId);
}
