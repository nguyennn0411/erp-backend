package com.company.erp.modules.identity.application;

import java.io.Serial;
import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.identity.domain.UserAccount;
import com.company.erp.modules.identity.domain.UserStatus;
import com.company.erp.modules.identity.repository.UserAccountRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.config.ErpProperties;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.ratelimit.RateLimiter;
import com.company.erp.shared.security.AuthenticatedUser;
import com.company.erp.shared.security.SecretEncryptor;

/**
 * Login flow: password step, then (if enrolled) TOTP / recovery code step. Between the two steps the
 * session holds only a short-lived pending marker, never an authenticated principal.
 */
@Service
public class AuthService {

    static final String MFA_PENDING_ATTR = "erp.mfa.pending";
    private static final Duration MFA_PENDING_TTL = Duration.ofMinutes(5);
    private static final int MFA_MAX_ATTEMPTS = 5;

    public enum LoginStatus { AUTHENTICATED, MFA_REQUIRED }

    public record LoginResult(LoginStatus status, AuthenticatedUser user) {
    }

    record MfaPending(UUID userId, Instant expiresAt, int attempts) implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;
    }

    private final UserAccountRepository users;
    private final PasswordEncoder passwordEncoder;
    private final SessionManager sessionManager;
    private final TotpService totp;
    private final RecoveryCodeService recoveryCodes;
    private final SecretEncryptor encryptor;
    private final RateLimiter rateLimiter;
    private final AuditPublisher audit;
    private final ErpProperties.Security securityProps;
    private final ErpProperties.RateLimit rateProps;
    /** Hash used to equalize timing when the email does not exist. */
    private final String dummyHash;

    public AuthService(UserAccountRepository users, PasswordEncoder passwordEncoder, SessionManager sessionManager,
            TotpService totp, RecoveryCodeService recoveryCodes, SecretEncryptor encryptor, RateLimiter rateLimiter,
            AuditPublisher audit, ErpProperties properties) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.sessionManager = sessionManager;
        this.totp = totp;
        this.recoveryCodes = recoveryCodes;
        this.encryptor = encryptor;
        this.rateLimiter = rateLimiter;
        this.audit = audit;
        this.securityProps = properties.security();
        this.rateProps = properties.rateLimit();
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional(noRollbackFor = ErpException.class)
    public LoginResult login(String rawEmail, String password, HttpServletRequest request, HttpServletResponse response) {
        String email = UserAccount.normalizeEmail(rawEmail);
        Duration window = Duration.ofMinutes(rateProps.loginWindowMinutes());
        rateLimiter.acquireOrThrow("login:ip:" + request.getRemoteAddr(), rateProps.loginPerIpPerWindow(), window);
        rateLimiter.acquireOrThrow("login:acct:" + email, rateProps.loginPerAccountPerWindow(), window);

        UserAccount user = users.findByEmail(email).orElse(null);
        if (user == null) {
            passwordEncoder.matches(password, dummyHash);
            audit.recordAs(null, email, "auth.login_failed", "Login failed: unknown account", Map.of("reason", "unknown_account"));
            throw invalidCredentials();
        }
        Instant now = Instant.now();
        if (user.isLocked(now)) {
            audit.recordAs(user.getId(), email, "auth.login_blocked", "Login blocked: account temporarily locked", Map.of());
            throw new ErpException(HttpStatus.LOCKED, "ACCOUNT_LOCKED",
                    "Account temporarily locked after repeated failed logins");
        }
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            user.registerFailedLogin(securityProps.maxFailedLogins(),
                    now.plus(securityProps.lockoutMinutes(), ChronoUnit.MINUTES));
            audit.recordAs(user.getId(), email, "auth.login_failed", "Login failed: wrong password",
                    Map.of("reason", "bad_password", "locked", user.isLocked(now)));
            throw invalidCredentials();
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            audit.recordAs(user.getId(), email, "auth.login_blocked", "Login blocked: account disabled", Map.of());
            throw new ErpException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Account is disabled");
        }
        upgradeHashIfNeeded(user, password);

        if (user.isMfaEnabled()) {
            HttpSession session = request.getSession(true);
            session.setAttribute(MFA_PENDING_ATTR, new MfaPending(user.getId(), now.plus(MFA_PENDING_TTL), 0));
            return new LoginResult(LoginStatus.MFA_REQUIRED, null);
        }
        return complete(user, "password", request, response);
    }

    @Transactional(noRollbackFor = ErpException.class)
    public LoginResult verifyMfa(String code, String recoveryCode, HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession(false);
        MfaPending pending = session == null ? null : (MfaPending) session.getAttribute(MFA_PENDING_ATTR);
        if (pending == null || pending.expiresAt().isBefore(Instant.now())) {
            if (session != null) {
                session.removeAttribute(MFA_PENDING_ATTR);
            }
            throw new ErpException(HttpStatus.UNAUTHORIZED, "MFA_SESSION_EXPIRED", "Sign in again");
        }
        if (pending.attempts() >= MFA_MAX_ATTEMPTS) {
            session.removeAttribute(MFA_PENDING_ATTR);
            throw new ErpException(HttpStatus.UNAUTHORIZED, "MFA_TOO_MANY_ATTEMPTS", "Too many invalid codes, sign in again");
        }
        UserAccount user = users.findById(pending.userId())
                .filter(u -> u.getStatus() == UserStatus.ACTIVE && u.isMfaEnabled())
                .orElseThrow(() -> new ErpException(HttpStatus.UNAUTHORIZED, "MFA_SESSION_EXPIRED", "Sign in again"));

        boolean ok;
        String method;
        if (recoveryCode != null && !recoveryCode.isBlank()) {
            ok = recoveryCodes.consume(user.getId(), recoveryCode);
            method = "recovery_code";
        } else {
            String secret = encryptor.decrypt(user.getMfaSecretEnc());
            OptionalLong step = totp.verify(secret, code, user.getMfaLastUsedStep());
            ok = step.isPresent();
            if (ok) {
                user.markTotpStepUsed(step.getAsLong());
            }
            method = "totp";
        }
        if (!ok) {
            session.setAttribute(MFA_PENDING_ATTR, new MfaPending(pending.userId(), pending.expiresAt(), pending.attempts() + 1));
            audit.recordAs(user.getId(), user.getEmail(), "auth.mfa_failed", "Invalid MFA code", Map.of("method", method));
            throw new ErpException(HttpStatus.UNAUTHORIZED, "MFA_INVALID_CODE", "Invalid verification code");
        }
        return complete(user, method, request, response);
    }

    private LoginResult complete(UserAccount user, String method, HttpServletRequest request, HttpServletResponse response) {
        user.registerSuccessfulLogin(Instant.now());
        AuthenticatedUser principal = SessionManager.principalOf(user);
        sessionManager.establish(principal, request, response);
        rateLimiter.reset("login:acct:" + user.getEmail());
        audit.recordAs(user.getId(), user.getEmail(), "auth.login_succeeded", "Signed in", Map.of("method", method));
        return new LoginResult(LoginStatus.AUTHENTICATED, principal);
    }

    private void upgradeHashIfNeeded(UserAccount user, String password) {
        if (passwordEncoder.upgradeEncoding(user.getPasswordHash())) {
            user.changePassword(passwordEncoder.encode(password), user.isMustChangePassword());
        }
    }

    private static ErpException invalidCredentials() {
        return new ErpException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password");
    }
}
