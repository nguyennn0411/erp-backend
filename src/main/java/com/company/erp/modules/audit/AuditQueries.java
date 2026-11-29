package com.company.erp.modules.audit;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Public read API of the audit module. */
public interface AuditQueries {

    List<AuditEntry> recent(UUID companyId);

    record AuditEntry(UUID id, String action, String resourceType, String resourceId, String summary, UUID actorUserId,
            String actorEmail, Instant createdAt) {
    }
}
