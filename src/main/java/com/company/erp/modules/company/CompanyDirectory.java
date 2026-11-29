package com.company.erp.modules.company;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Public, read-only API of the company module for other modules. */
public interface CompanyDirectory {

    Optional<CompanySummary> findById(UUID companyId);

    List<CompanySummary> findAllByIds(Collection<UUID> ids);

    /** All active companies (super admin company switcher). */
    List<CompanySummary> findAllActive();

    boolean branchExists(UUID companyId, UUID branchId);

    BranchStats branchStats(UUID companyId);

    record CompanySummary(UUID id, String code, String name, String status, boolean requireMfa, String baseCurrency,
            String timezone, String defaultLocale) {
        public boolean active() {
            return "ACTIVE".equals(status);
        }
    }

    record BranchStats(long total, long active) {
    }
}
