package com.company.erp.modules.projects.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.projects.domain.ProjectMember;

public interface ProjectMemberRepository extends JpaRepository<ProjectMember, UUID> {

    List<ProjectMember> findByCompanyIdAndProjectIdOrderByCreatedAtAsc(UUID companyId, UUID projectId);

    Optional<ProjectMember> findByCompanyIdAndProjectIdAndUserId(UUID companyId, UUID projectId, UUID userId);

    @Query("select m.projectId from ProjectMember m where m.companyId = :companyId and m.userId = :userId")
    List<UUID> projectIdsOf(@Param("companyId") UUID companyId, @Param("userId") UUID userId);

    long countByCompanyIdAndProjectId(UUID companyId, UUID projectId);
}
