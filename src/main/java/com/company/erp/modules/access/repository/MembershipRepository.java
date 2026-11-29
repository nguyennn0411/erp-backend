package com.company.erp.modules.access.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.access.domain.Membership;

public interface MembershipRepository extends JpaRepository<Membership, UUID> {

    Optional<Membership> findByCompanyIdAndUserId(UUID companyId, UUID userId);

    Optional<Membership> findByIdAndCompanyId(UUID id, UUID companyId);

    List<Membership> findByUserIdAndStatus(UUID userId, Membership.Status status);

    List<Membership> findByCompanyId(UUID companyId);

    List<Membership> findByCompanyIdAndUserIdIn(UUID companyId, java.util.Collection<UUID> userIds);

    long countByCompanyId(UUID companyId);

    long countByCompanyIdAndStatus(UUID companyId, Membership.Status status);

    interface GrantRow {
        String getPermission();

        String getScopeType();

        UUID getScopeId();
    }

    @Query(value = """
            select rp.permission_code as permission, ra.scope_type as scopeType, ra.scope_id as scopeId
            from role_assignments ra
            join roles r on r.id = ra.role_id
            join role_permissions rp on rp.role_id = r.id
            where ra.membership_id = :membershipId and r.company_id = :companyId
            """, nativeQuery = true)
    List<GrantRow> findGrants(@Param("membershipId") UUID membershipId, @Param("companyId") UUID companyId);

    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            delete from role_assignments ra using company_memberships m
            where ra.membership_id = m.id and m.company_id = :companyId
              and ra.scope_type = :scopeType and ra.scope_id = :scopeId
            """, nativeQuery = true)
    int deleteScopedAssignments(@Param("companyId") UUID companyId, @Param("scopeType") String scopeType,
            @Param("scopeId") UUID scopeId);

    @Query(value = """
            select count(distinct m.id) from company_memberships m
            join role_assignments ra on ra.membership_id = m.id
            join roles r on r.id = ra.role_id
            where m.company_id = :companyId and m.status = 'ACTIVE' and r.code = 'OWNER' and r.system_role = true
              and ra.scope_type = 'COMPANY' and m.id <> :excludeMembershipId
            """, nativeQuery = true)
    long countActiveOwnersExcluding(@Param("companyId") UUID companyId, @Param("excludeMembershipId") UUID excludeMembershipId);
}
