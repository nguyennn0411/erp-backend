package com.company.erp.modules.access;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Public read API of company memberships for other modules (department managers, project members,
 * employee account links, task assignees). Returns display data only.
 */
public interface MemberDirectory {

    /** True if the user has an ACTIVE membership in the company. */
    boolean isActiveMember(UUID companyId, UUID userId);

    /** Display info for the given users that are members (any status) of the company. */
    Map<UUID, MemberInfo> find(UUID companyId, Collection<UUID> userIds);

    record MemberInfo(UUID userId, String email, String fullName, boolean active) {
    }
}
