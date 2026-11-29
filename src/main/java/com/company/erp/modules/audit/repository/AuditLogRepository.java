package com.company.erp.modules.audit.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.audit.domain.AuditLog;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {

    @Query("""
            select a from AuditLog a where a.companyId = :companyId
              and (:action is null or a.action like concat(cast(:action as string), '%'))
              and (:resourceType is null or a.resourceType = :resourceType)
              and (:actorId is null or a.actorUserId = :actorId)
              and (cast(:fromTs as timestamp) is null or a.createdAt >= :fromTs)
              and (cast(:toTs as timestamp) is null or a.createdAt < :toTs)
            """)
    Page<AuditLog> search(@Param("companyId") UUID companyId, @Param("action") String action,
            @Param("resourceType") String resourceType, @Param("actorId") UUID actorId,
            @Param("fromTs") Instant from, @Param("toTs") Instant to, Pageable pageable);

    List<AuditLog> findTop10ByCompanyIdOrderByCreatedAtDesc(UUID companyId);

    List<AuditLog> findTop20ByActorUserIdOrderByCreatedAtDesc(UUID actorUserId);
}
