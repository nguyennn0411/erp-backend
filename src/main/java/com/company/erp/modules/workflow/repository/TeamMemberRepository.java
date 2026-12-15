package com.company.erp.modules.workflow.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.workflow.domain.TeamMember;

public interface TeamMemberRepository extends JpaRepository<TeamMember, UUID> {

    List<TeamMember> findByCompanyId(UUID companyId);

    Optional<TeamMember> findByCompanyIdAndUserId(UUID companyId, UUID userId);
}
