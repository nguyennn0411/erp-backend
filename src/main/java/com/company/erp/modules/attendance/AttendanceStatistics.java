package com.company.erp.modules.attendance;

import java.util.UUID;

/** Public statistics API of the attendance module (dashboard). */
public interface AttendanceStatistics {

    /** Employees who checked in today (company time zone). */
    long checkedInToday(UUID companyId);
}
