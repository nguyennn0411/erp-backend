package com.company.erp.modules.access;

import java.util.UUID;

/** Public read API of the access module for dashboards. */
public interface MemberStatistics {

    Stats forCompany(UUID companyId);

    record Stats(long totalMembers, long activeMembers, long suspendedMembers, long mfaEnabledMembers, long roles) {
    }
}
