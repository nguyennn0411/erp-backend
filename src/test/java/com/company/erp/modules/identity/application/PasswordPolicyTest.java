package com.company.erp.modules.identity.application;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.company.erp.shared.exceptions.ErpException;

class PasswordPolicyTest {

    @Test
    void acceptsLongPasswordWithLettersAndDigits() {
        assertThatCode(() -> PasswordPolicy.validate("correct horse 42 battery", "an@x.vn")).doesNotThrowAnyException();
    }

    @Test
    void rejectsShortPassword() {
        assertThatThrownBy(() -> PasswordPolicy.validate("short1", "an@x.vn"))
                .isInstanceOf(ErpException.class).hasFieldOrPropertyWithValue("code", "PASSWORD_POLICY_LENGTH");
    }

    @Test
    void rejectsPasswordWithoutDigits() {
        assertThatThrownBy(() -> PasswordPolicy.validate("onlyletterspassword", "an@x.vn"))
                .hasFieldOrPropertyWithValue("code", "PASSWORD_POLICY_COMPLEXITY");
    }

    @Test
    void rejectsPasswordContainingEmailName() {
        assertThatThrownBy(() -> PasswordPolicy.validate("nguyenvan123456", "nguyenvan@x.vn"))
                .hasFieldOrPropertyWithValue("code", "PASSWORD_POLICY_CONTAINS_EMAIL");
    }
}
