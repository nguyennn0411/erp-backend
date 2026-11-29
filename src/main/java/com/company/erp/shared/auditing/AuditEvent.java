package com.company.erp.shared.auditing;

import java.util.Map;
import java.util.UUID;

/**
 * Domain event describing an auditable action. Published by business modules, persisted by the audit
 * module in the same transaction. {@code details} must never contain secrets, passwords, tokens or
 * payroll values.
 */
public record AuditEvent(
        UUID companyId,
        UUID actorUserId,
        String actorEmail,
        String action,
        String resourceType,
        String resourceId,
        String summary,
        Map<String, Object> details) {
}
