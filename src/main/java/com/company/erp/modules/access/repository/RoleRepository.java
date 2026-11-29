package com.company.erp.modules.access.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.access.domain.Role;

public interface RoleRepository extends JpaRepository<Role, UUID> {

    List<Role> findByCompanyIdOrderBySystemRoleDescNameAsc(UUID companyId);

    Optional<Role> findByIdAndCompanyId(UUID id, UUID companyId);

    Optional<Role> findByCompanyIdAndCode(UUID companyId, String code);

    @Query("select count(r) > 0 from Role r where r.companyId = :companyId and lower(r.code) = lower(:code)")
    boolean codeExists(@Param("companyId") UUID companyId, @Param("code") String code);

    @Query("select count(a) from RoleAssignment a where a.roleId = :roleId")
    long countAssignments(@Param("roleId") UUID roleId);

    @Query("select a.roleId, count(distinct a.membership.id) from RoleAssignment a where a.membership.companyId = :companyId group by a.roleId")
    List<Object[]> memberCountsByRole(@Param("companyId") UUID companyId);
}
