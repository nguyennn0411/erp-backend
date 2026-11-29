package com.company.erp.modules.identity.application;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.identity.domain.UserAccount;
import com.company.erp.modules.identity.domain.UserStatus;
import com.company.erp.modules.identity.repository.UserAccountRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

/** Platform-level user administration, restricted to super admins. */
@Service
public class AdminUserService {

    public record AdminUserView(UUID id, String email, String fullName, String status, boolean superAdmin,
            boolean mfaEnabled, boolean locked, Instant lastLoginAt, Instant createdAt) {
    }

    private final UserAccountRepository users;
    private final AccessControl access;
    private final SessionManager sessions;
    private final AuditPublisher audit;

    public AdminUserService(UserAccountRepository users, AccessControl access, SessionManager sessions, AuditPublisher audit) {
        this.users = users;
        this.access = access;
        this.sessions = sessions;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminUserView> search(String q, Pageable pageable) {
        access.requireSuperAdmin();
        String query = q == null || q.isBlank() ? null : q.trim();
        return PageResponse.of(users.search(query, pageable), AdminUserService::toView);
    }

    @Transactional
    public AdminUserView setStatus(UUID userId, UserStatus status) {
        access.requireSuperAdmin();
        if (userId.equals(CurrentUser.id())) {
            throw ErpException.badRequest("CANNOT_CHANGE_OWN_STATUS", "You cannot change your own account status");
        }
        UserAccount u = users.findById(userId).orElseThrow(() -> ErpException.notFound("user"));
        u.setStatus(status);
        int revoked = status == UserStatus.DISABLED ? sessions.revokeAll(userId, null) : 0;
        audit.recordFor(null, "admin.user_status_changed", "user", userId, "Set account status to " + status,
                Map.of("status", status.name(), "sessionsRevoked", revoked));
        return toView(u);
    }

    @Transactional
    public AdminUserView unlock(UUID userId) {
        access.requireSuperAdmin();
        UserAccount u = users.findById(userId).orElseThrow(() -> ErpException.notFound("user"));
        u.unlock();
        audit.recordFor(null, "admin.user_unlocked", "user", userId, "Unlocked account", Map.of());
        return toView(u);
    }

    static AdminUserView toView(UserAccount u) {
        return new AdminUserView(u.getId(), u.getEmail(), u.getFullName(), u.getStatus().name(), u.isSuperAdmin(),
                u.isMfaEnabled(), u.isLocked(Instant.now()), u.getLastLoginAt(), u.getCreatedAt());
    }
}
