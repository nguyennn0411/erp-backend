package com.company.erp.shared.notifications;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Tells people about something that concerns them. Published inside the business transaction; the notifications module stores it
 * in the same transaction, so nobody is told about something that was rolled back.
 *
 * @param kind      what happened; the client has a text for each kind
 * @param params    values for that text
 * @param dedupeKey at most one notification per person with this key; {@code null}: always a new one
 */
public record NotificationEvent(UUID companyId, Set<UUID> recipients, String kind, String subjectType, UUID subjectId, Map<String, String> params,
        String dedupeKey) {
}
