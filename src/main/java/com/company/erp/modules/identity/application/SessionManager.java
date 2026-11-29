package com.company.erp.modules.identity.application;

import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Component;

import com.company.erp.modules.identity.domain.UserAccount;
import com.company.erp.shared.security.AuthenticatedUser;

/** Creates, refreshes and revokes server-side sessions. */
@Component
public class SessionManager {

    private final SecurityContextRepository contextRepository;
    private final FindByIndexNameSessionRepository<? extends Session> sessions;

    public SessionManager(SecurityContextRepository contextRepository,
            FindByIndexNameSessionRepository<? extends Session> sessions) {
        this.contextRepository = contextRepository;
        this.sessions = sessions;
    }

    public static AuthenticatedUser principalOf(UserAccount user) {
        return new AuthenticatedUser(user.getId(), user.getEmail(), user.getFullName(), user.isSuperAdmin(),
                user.isMfaEnabled(), user.isMustChangePassword());
    }

    /** Establishes an authenticated session, rotating the session id to prevent fixation. */
    public void establish(AuthenticatedUser principal, HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession(true);
        request.changeSessionId();
        session.removeAttribute(AuthService.MFA_PENDING_ATTR);
        store(principal, request, response);
    }

    /** Replaces the principal of the current session (e.g. after enabling MFA). */
    public void refresh(AuthenticatedUser principal, HttpServletRequest request, HttpServletResponse response) {
        store(principal, request, response);
    }

    private void store(AuthenticatedUser principal, HttpServletRequest request, HttpServletResponse response) {
        List<SimpleGrantedAuthority> authorities = principal.superAdmin()
                ? List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_SUPER_ADMIN"))
                : List.of(new SimpleGrantedAuthority("ROLE_USER"));
        var auth = UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
    }

    public void logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }

    /** Revokes all sessions of a user, optionally keeping one (the caller's current session). */
    public int revokeAll(UUID userId, String keepSessionId) {
        var found = sessions.findByPrincipalName(userId.toString());
        int count = 0;
        for (String id : found.keySet()) {
            if (!id.equals(keepSessionId)) {
                sessions.deleteById(id);
                count++;
            }
        }
        return count;
    }
}
