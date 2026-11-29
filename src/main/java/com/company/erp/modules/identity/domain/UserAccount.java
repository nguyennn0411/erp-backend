package com.company.erp.modules.identity.domain;

import java.time.Instant;
import java.util.Locale;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "users")
public class UserAccount extends BaseEntity {

    @Column(nullable = false, length = 320)
    private String email;

    @Column(name = "full_name", nullable = false, length = 200)
    private String fullName;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserStatus status = UserStatus.ACTIVE;

    @Column(name = "super_admin", nullable = false)
    private boolean superAdmin;

    @Column(name = "must_change_password", nullable = false)
    private boolean mustChangePassword;

    @Column(name = "mfa_enabled", nullable = false)
    private boolean mfaEnabled;

    @Column(name = "mfa_secret_enc", length = 512)
    private String mfaSecretEnc;

    @Column(name = "mfa_pending_secret_enc", length = 512)
    private String mfaPendingSecretEnc;

    @Column(name = "mfa_last_used_step")
    private Long mfaLastUsedStep;

    @Column(name = "failed_login_attempts", nullable = false)
    private int failedLoginAttempts;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;

    @Column(nullable = false, length = 10)
    private String locale = "vi";

    protected UserAccount() {
    }

    public UserAccount(String email, String fullName, String passwordHash) {
        this.email = normalizeEmail(email);
        this.fullName = fullName.trim();
        this.passwordHash = passwordHash;
        this.passwordChangedAt = Instant.now();
    }

    public static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    public void registerFailedLogin(int maxAttempts, Instant lockUntil) {
        failedLoginAttempts++;
        if (failedLoginAttempts >= maxAttempts) {
            lockedUntil = lockUntil;
            failedLoginAttempts = 0;
        }
    }

    public void registerSuccessfulLogin(Instant now) {
        failedLoginAttempts = 0;
        lockedUntil = null;
        lastLoginAt = now;
    }

    public void unlock() {
        failedLoginAttempts = 0;
        lockedUntil = null;
    }

    public void changePassword(String newHash, boolean mustChange) {
        this.passwordHash = newHash;
        this.mustChangePassword = mustChange;
        this.passwordChangedAt = Instant.now();
    }

    public void startMfaEnrollment(String encryptedSecret) {
        this.mfaPendingSecretEnc = encryptedSecret;
    }

    public void enableMfa(long usedStep) {
        this.mfaSecretEnc = this.mfaPendingSecretEnc;
        this.mfaPendingSecretEnc = null;
        this.mfaEnabled = true;
        this.mfaLastUsedStep = usedStep;
    }

    public void disableMfa() {
        this.mfaEnabled = false;
        this.mfaSecretEnc = null;
        this.mfaPendingSecretEnc = null;
        this.mfaLastUsedStep = null;
    }

    public void markTotpStepUsed(long step) {
        this.mfaLastUsedStep = step;
    }

    public void updateProfile(String fullName, String locale) {
        if (fullName != null && !fullName.isBlank()) {
            this.fullName = fullName.trim();
        }
        if (locale != null) {
            this.locale = locale;
        }
    }

    public void setStatus(UserStatus status) {
        this.status = status;
    }

    public void grantSuperAdmin() {
        this.superAdmin = true;
    }

    public String getEmail() {
        return email;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public UserStatus getStatus() {
        return status;
    }

    public boolean isSuperAdmin() {
        return superAdmin;
    }

    public boolean isMustChangePassword() {
        return mustChangePassword;
    }

    public boolean isMfaEnabled() {
        return mfaEnabled;
    }

    public String getMfaSecretEnc() {
        return mfaSecretEnc;
    }

    public String getMfaPendingSecretEnc() {
        return mfaPendingSecretEnc;
    }

    public Long getMfaLastUsedStep() {
        return mfaLastUsedStep;
    }

    public int getFailedLoginAttempts() {
        return failedLoginAttempts;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    public Instant getPasswordChangedAt() {
        return passwordChangedAt;
    }

    public String getLocale() {
        return locale;
    }
}
