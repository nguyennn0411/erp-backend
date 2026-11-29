package com.company.erp.modules.identity.application;

import java.util.List;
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
import com.company.erp.modules.identity.repository.UserAccountRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.config.ErpProperties;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.SecretEncryptor;

/** Self-service account operations for the signed-in user. */
@Service
public class AccountService {

    public record MfaSetup(String secret, String otpauthUri) {
    }

    public record AccountView(UUID id, String email, String fullName, String locale, boolean superAdmin,
            boolean mfaEnabled, long recoveryCodesRemaining, boolean mustChangePassword,
            java.time.Instant lastLoginAt, java.time.Instant passwordChangedAt) {
    }

    private final UserAccountRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TotpService totp;
    private final RecoveryCodeService recoveryCodes;
    private final SecretEncryptor encryptor;
    private final SessionManager sessionManager;
    private final AuditPublisher audit;
    private final String issuer;

    public AccountService(UserAccountRepository users, PasswordEncoder passwordEncoder, TotpService totp,
            RecoveryCodeService recoveryCodes, SecretEncryptor encryptor, SessionManager sessionManager,
            AuditPublisher audit, ErpProperties properties) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.totp = totp;
        this.recoveryCodes = recoveryCodes;
        this.encryptor = encryptor;
        this.sessionManager = sessionManager;
        this.audit = audit;
        this.issuer = properties.security().mfaIssuer();
    }

    @Transactional(readOnly = true)
    public AccountView me() {
        UserAccount u = current();
        return new AccountView(u.getId(), u.getEmail(), u.getFullName(), u.getLocale(), u.isSuperAdmin(), u.isMfaEnabled(),
                u.isMfaEnabled() ? recoveryCodes.remaining(u.getId()) : 0, u.isMustChangePassword(), u.getLastLoginAt(),
                u.getPasswordChangedAt());
    }

    @Transactional
    public AccountView updateProfile(String fullName, String locale, HttpServletRequest req, HttpServletResponse res) {
        UserAccount u = current();
        u.updateProfile(fullName, locale);
        sessionManager.refresh(CurrentUser.require().withFullName(u.getFullName()), req, res);
        audit.record("account.profile_updated", "user", u.getId(), "Updated own profile", Map.of());
        return me();
    }

    @Transactional
    public void changePassword(String currentPassword, String newPassword, HttpServletRequest req, HttpServletResponse res) {
        UserAccount u = current();
        if (!passwordEncoder.matches(currentPassword, u.getPasswordHash())) {
            throw new ErpException(HttpStatus.BAD_REQUEST, "INVALID_CURRENT_PASSWORD", "Current password is incorrect");
        }
        if (passwordEncoder.matches(newPassword, u.getPasswordHash())) {
            throw ErpException.badRequest("PASSWORD_REUSED", "New password must differ from the current password");
        }
        PasswordPolicy.validate(newPassword, u.getEmail());
        u.changePassword(passwordEncoder.encode(newPassword), false);
        HttpSession session = req.getSession(false);
        int revoked = sessionManager.revokeAll(u.getId(), session == null ? null : session.getId());
        sessionManager.refresh(CurrentUser.require().withMustChangePassword(false), req, res);
        audit.record("account.password_changed", "user", u.getId(), "Changed password", Map.of("otherSessionsRevoked", revoked));
    }

    @Transactional
    public MfaSetup startMfaSetup() {
        UserAccount u = current();
        if (u.isMfaEnabled()) {
            throw ErpException.conflict("MFA_ALREADY_ENABLED", "MFA is already enabled");
        }
        String secret = totp.generateSecret();
        u.startMfaEnrollment(encryptor.encrypt(secret));
        return new MfaSetup(secret, totp.otpAuthUri(issuer, u.getEmail(), secret));
    }

    @Transactional
    public List<String> enableMfa(String code, HttpServletRequest req, HttpServletResponse res) {
        UserAccount u = current();
        if (u.isMfaEnabled()) {
            throw ErpException.conflict("MFA_ALREADY_ENABLED", "MFA is already enabled");
        }
        if (u.getMfaPendingSecretEnc() == null) {
            throw ErpException.badRequest("MFA_SETUP_NOT_STARTED", "Start MFA setup first");
        }
        OptionalLong step = totp.verify(encryptor.decrypt(u.getMfaPendingSecretEnc()), code, null);
        if (step.isEmpty()) {
            throw ErpException.badRequest("MFA_INVALID_CODE", "Invalid verification code");
        }
        u.enableMfa(step.getAsLong());
        List<String> codes = recoveryCodes.regenerate(u.getId());
        sessionManager.refresh(CurrentUser.require().withMfaEnabled(true), req, res);
        audit.record("account.mfa_enabled", "user", u.getId(), "Enabled two-factor authentication", Map.of());
        return codes;
    }

    @Transactional
    public void disableMfa(String password, String code, HttpServletRequest req, HttpServletResponse res) {
        UserAccount u = current();
        if (!u.isMfaEnabled()) {
            throw ErpException.badRequest("MFA_NOT_ENABLED", "MFA is not enabled");
        }
        verifyPasswordAndCode(u, password, code);
        u.disableMfa();
        recoveryCodes.deleteAll(u.getId());
        sessionManager.refresh(CurrentUser.require().withMfaEnabled(false), req, res);
        audit.record("account.mfa_disabled", "user", u.getId(), "Disabled two-factor authentication", Map.of());
    }

    @Transactional
    public List<String> regenerateRecoveryCodes(String password, String code) {
        UserAccount u = current();
        if (!u.isMfaEnabled()) {
            throw ErpException.badRequest("MFA_NOT_ENABLED", "MFA is not enabled");
        }
        verifyPasswordAndCode(u, password, code);
        List<String> codes = recoveryCodes.regenerate(u.getId());
        audit.record("account.recovery_codes_regenerated", "user", u.getId(), "Regenerated MFA recovery codes", Map.of());
        return codes;
    }

    private void verifyPasswordAndCode(UserAccount u, String password, String code) {
        if (!passwordEncoder.matches(password, u.getPasswordHash())) {
            throw new ErpException(HttpStatus.BAD_REQUEST, "INVALID_CURRENT_PASSWORD", "Current password is incorrect");
        }
        OptionalLong step = totp.verify(encryptor.decrypt(u.getMfaSecretEnc()), code, u.getMfaLastUsedStep());
        if (step.isEmpty()) {
            throw ErpException.badRequest("MFA_INVALID_CODE", "Invalid verification code");
        }
        u.markTotpStepUsed(step.getAsLong());
    }

    private UserAccount current() {
        return users.findById(CurrentUser.id())
                .orElseThrow(() -> new ErpException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication required"));
    }
}
