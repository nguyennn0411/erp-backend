package com.company.erp.modules.customers;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Public API of the customers module for store integrations (system context, explicit company).
 * Idempotent and deduplicating: a store customer is matched by its store link, then by email within the company.
 */
public interface CustomerImport {

    UUID importFromStore(UUID companyId, UUID storeId, CustomerData data);

    Optional<UUID> customerIdForExternal(UUID storeId, String externalCustomerId);

    /** Privacy request: removes personal data of the store customer (if not used by another store). */
    Optional<UUID> redact(UUID companyId, UUID storeId, String externalCustomerId);

    /** Shop redaction (48h after uninstall): redacts every customer linked only to this store. */
    int redactStore(UUID companyId, UUID storeId);

    /** Customer personal data held for a data request (customers/data_request). */
    Optional<Map<String, Object>> dataExport(UUID companyId, UUID storeId, String externalCustomerId);

    Map<UUID, String> names(UUID companyId, Collection<UUID> customerIds);

    record CustomerData(String externalId, String firstName, String lastName, String email, String phone, long ordersCount,
            BigDecimal amountSpent, String currency, Instant updatedAt) {
        public String fullName() {
            String n = ((firstName == null ? "" : firstName) + " " + (lastName == null ? "" : lastName)).trim();
            return n.isEmpty() ? (email == null ? null : email) : n;
        }
    }
}
