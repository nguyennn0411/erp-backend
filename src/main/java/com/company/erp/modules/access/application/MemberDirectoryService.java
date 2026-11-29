package com.company.erp.modules.access.application;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.access.MemberDirectory;
import com.company.erp.modules.access.domain.Membership;
import com.company.erp.modules.access.repository.MembershipRepository;
import com.company.erp.modules.identity.UserDirectory;

@Service
class MemberDirectoryService implements MemberDirectory {

    private final MembershipRepository memberships;
    private final UserDirectory users;

    MemberDirectoryService(MembershipRepository memberships, UserDirectory users) {
        this.memberships = memberships;
        this.users = users;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isActiveMember(UUID companyId, UUID userId) {
        if (companyId == null || userId == null) return false;
        return memberships.findByCompanyIdAndUserId(companyId, userId)
                .map(m -> m.getStatus() == Membership.Status.ACTIVE).orElse(false)
                && users.findById(userId).map(u -> "ACTIVE".equals(u.status())).orElse(false);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, MemberInfo> find(UUID companyId, Collection<UUID> userIds) {
        Map<UUID, MemberInfo> out = new HashMap<>();
        if (userIds == null || userIds.isEmpty()) return out;
        Set<UUID> ids = Set.copyOf(userIds.stream().filter(java.util.Objects::nonNull).toList());
        Map<UUID, Membership.Status> statuses = new HashMap<>();
        memberships.findByCompanyIdAndUserIdIn(companyId, ids).forEach(m -> statuses.put(m.getUserId(), m.getStatus()));
        users.findAllByIds(statuses.keySet()).forEach(u -> out.put(u.id(), new MemberInfo(u.id(), u.email(), u.fullName(),
                statuses.get(u.id()) == Membership.Status.ACTIVE && "ACTIVE".equals(u.status()))));
        return out;
    }
}
