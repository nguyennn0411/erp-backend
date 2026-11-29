package com.company.erp.modules.identity.api;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.identity.application.AuthService;
import com.company.erp.modules.identity.application.SessionManager;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.security.AuthenticatedUser;
import com.company.erp.shared.security.CurrentUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication")
class AuthController {

    record LoginRequest(@NotBlank @Email @Size(max = 320) String email, @NotBlank @Size(max = 128) String password) {
    }

    record MfaVerifyRequest(@Pattern(regexp = "\\d{6}") String code, @Size(max = 32) String recoveryCode) {
    }

    record SessionUser(String id, String email, String fullName, boolean superAdmin, boolean mfaEnabled,
            boolean mustChangePassword) {
        static SessionUser of(AuthenticatedUser u) {
            return new SessionUser(u.id().toString(), u.email(), u.fullName(), u.superAdmin(), u.mfaEnabled(),
                    u.mustChangePassword());
        }
    }

    record LoginResponse(String status, SessionUser user) {
    }

    record SessionResponse(boolean authenticated, SessionUser user) {
    }

    private final AuthService authService;
    private final SessionManager sessionManager;
    private final AuditPublisher audit;

    AuthController(AuthService authService, SessionManager sessionManager, AuditPublisher audit) {
        this.authService = authService;
        this.sessionManager = sessionManager;
        this.audit = audit;
    }

    @GetMapping("/csrf")
    @Operation(summary = "Issue the CSRF token cookie (XSRF-TOKEN); call once before the first mutating request")
    Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    @GetMapping("/session")
    @Operation(summary = "Current session state (never 401)")
    SessionResponse session() {
        return CurrentUser.find().map(u -> new SessionResponse(true, SessionUser.of(u)))
                .orElse(new SessionResponse(false, null));
    }

    @PostMapping("/login")
    @Operation(summary = "Password step. Returns MFA_REQUIRED when the account has two-factor authentication")
    LoginResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest req, HttpServletResponse res) {
        AuthService.LoginResult r = authService.login(body.email(), body.password(), req, res);
        return new LoginResponse(r.status().name(), r.user() == null ? null : SessionUser.of(r.user()));
    }

    @PostMapping("/mfa/verify")
    @Operation(summary = "Second factor: 6-digit TOTP code or a one-time recovery code")
    LoginResponse verifyMfa(@Valid @RequestBody MfaVerifyRequest body, HttpServletRequest req, HttpServletResponse res) {
        AuthService.LoginResult r = authService.verifyMfa(body.code(), body.recoveryCode(), req, res);
        return new LoginResponse(r.status().name(), SessionUser.of(r.user()));
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(HttpServletRequest req) {
        CurrentUser.find().ifPresent(u -> audit.recordAs(u.id(), u.email(), "auth.logout", "Signed out", Map.of()));
        sessionManager.logout(req);
        return ResponseEntity.noContent().build();
    }
}
