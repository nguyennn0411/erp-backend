package com.company.erp.modules.identity.api;

import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.identity.application.AccountService;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/account")
@Tag(name = "Account (self-service)")
class AccountController {

    record ProfileRequest(@Size(min = 1, max = 200) String fullName, @Pattern(regexp = "vi|en") String locale) {
    }

    record PasswordRequest(@NotBlank @Size(max = 128) String currentPassword, @NotBlank @Size(max = 128) String newPassword) {
    }

    record CodeRequest(@NotBlank @Pattern(regexp = "\\d{6}") String code) {
    }

    record PasswordAndCodeRequest(@NotBlank @Size(max = 128) String password, @NotBlank @Pattern(regexp = "\\d{6}") String code) {
    }

    record RecoveryCodesResponse(List<String> recoveryCodes) {
    }

    private final AccountService accounts;

    AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    AccountService.AccountView me() {
        return accounts.me();
    }

    @PatchMapping
    AccountService.AccountView updateProfile(@Valid @RequestBody ProfileRequest body, HttpServletRequest req,
            HttpServletResponse res) {
        return accounts.updateProfile(body.fullName(), body.locale(), req, res);
    }

    @PostMapping("/password")
    ResponseEntity<Void> changePassword(@Valid @RequestBody PasswordRequest body, HttpServletRequest req,
            HttpServletResponse res) {
        accounts.changePassword(body.currentPassword(), body.newPassword(), req, res);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/mfa/setup")
    AccountService.MfaSetup startMfa() {
        return accounts.startMfaSetup();
    }

    @PostMapping("/mfa/enable")
    RecoveryCodesResponse enableMfa(@Valid @RequestBody CodeRequest body, HttpServletRequest req, HttpServletResponse res) {
        return new RecoveryCodesResponse(accounts.enableMfa(body.code(), req, res));
    }

    @PostMapping("/mfa/disable")
    ResponseEntity<Void> disableMfa(@Valid @RequestBody PasswordAndCodeRequest body, HttpServletRequest req,
            HttpServletResponse res) {
        accounts.disableMfa(body.password(), body.code(), req, res);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/mfa/recovery-codes")
    RecoveryCodesResponse regenerate(@Valid @RequestBody PasswordAndCodeRequest body) {
        return new RecoveryCodesResponse(accounts.regenerateRecoveryCodes(body.password(), body.code()));
    }

    @GetMapping("/password-policy")
    Map<String, Object> passwordPolicy() {
        return Map.of("minLength", 12, "maxLength", 128, "requiresLetter", true, "requiresDigit", true);
    }
}
