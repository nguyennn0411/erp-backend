package com.company.erp.modules.payroll;

import java.util.UUID;

/** Public statistics API of the payroll module (dashboard). Counts only, never amounts. */
public interface PayrollStatistics {

    long pendingApprovals(UUID companyId);
}
