package com.company.erp.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

class SecretEncryptorTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

    @Test
    void roundTripsAndUsesRandomIv() {
        SecretEncryptor enc = new SecretEncryptor(KEY);
        String a = enc.encrypt("JBSWY3DPEHPK3PXP");
        String b = enc.encrypt("JBSWY3DPEHPK3PXP");
        assertThat(a).startsWith("v1:").isNotEqualTo(b).doesNotContain("JBSWY3DPEHPK3PXP");
        assertThat(enc.decrypt(a)).isEqualTo("JBSWY3DPEHPK3PXP");
    }

    @Test
    void detectsTampering() {
        SecretEncryptor enc = new SecretEncryptor(KEY);
        String ct = enc.encrypt("secret");
        byte[] raw = Base64.getDecoder().decode(ct.substring(3));
        raw[raw.length - 1] ^= 1;
        String tampered = "v1:" + Base64.getEncoder().encodeToString(raw);
        assertThatThrownBy(() -> enc.decrypt(tampered)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsMissingOrShortKey() {
        assertThatThrownBy(() -> new SecretEncryptor("")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SecretEncryptor(Base64.getEncoder().encodeToString(new byte[16])))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void decryptWithDifferentKeyFails() {
        String ct = new SecretEncryptor(KEY).encrypt("secret");
        byte[] other = new byte[32];
        other[0] = 1;
        SecretEncryptor wrong = new SecretEncryptor(Base64.getEncoder().encodeToString(other));
        assertThatThrownBy(() -> wrong.decrypt(ct)).isInstanceOf(IllegalStateException.class);
    }
}
