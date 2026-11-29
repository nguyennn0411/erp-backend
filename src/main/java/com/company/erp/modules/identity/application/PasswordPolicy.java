package com.company.erp.modules.identity.application;

import java.util.Locale;

import com.company.erp.shared.exceptions.ErpException;

/**
 * Password rules: 12-128 characters, at least one letter and one digit, must not contain the email
 * local part. Length is favoured over composition rules (NIST SP 800-63B).
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 128;

    private PasswordPolicy() {
    }

    public static void validate(String password, String email) {
        if (password == null || password.length() < MIN_LENGTH || password.length() > MAX_LENGTH) {
            throw ErpException.badRequest("PASSWORD_POLICY_LENGTH",
                    "Password must be between " + MIN_LENGTH + " and " + MAX_LENGTH + " characters");
        }
        boolean hasLetter = password.chars().anyMatch(Character::isLetter);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        if (!hasLetter || !hasDigit) {
            throw ErpException.badRequest("PASSWORD_POLICY_COMPLEXITY", "Password must contain letters and digits");
        }
        if (email != null && email.contains("@")) {
            String local = email.substring(0, email.indexOf('@')).toLowerCase(Locale.ROOT);
            if (local.length() >= 4 && password.toLowerCase(Locale.ROOT).contains(local)) {
                throw ErpException.badRequest("PASSWORD_POLICY_CONTAINS_EMAIL", "Password must not contain the email name");
            }
        }
    }
}
