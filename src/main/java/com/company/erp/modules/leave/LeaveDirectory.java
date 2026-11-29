package com.company.erp.modules.leave;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Public read API of approved leave, used by payroll. */
public interface LeaveDirectory {

    /** Approved leave days within [from, to] (clipped to the range, working days only). */
    LeaveDays approvedDays(UUID companyId, UUID employeeId, LocalDate from, LocalDate to);

    long pendingCount(UUID companyId);

    record LeaveDays(BigDecimal paid, BigDecimal unpaid) {
    }
}
