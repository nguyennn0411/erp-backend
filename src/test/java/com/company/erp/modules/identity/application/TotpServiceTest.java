package com.company.erp.modules.identity.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class TotpServiceTest {

    private static final byte[] RFC_KEY = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

    @Test
    void matchesRfc6238TestVectorsForSha1() {
        // RFC 6238 Appendix B (SHA1, 8 digits)
        assertThat(TotpService.generate(RFC_KEY, 59 / 30, 8)).isEqualTo("94287082");
        assertThat(TotpService.generate(RFC_KEY, 1111111109L / 30, 8)).isEqualTo("07081804");
        assertThat(TotpService.generate(RFC_KEY, 1234567890L / 30, 8)).isEqualTo("89005924");
        assertThat(TotpService.generate(RFC_KEY, 20000000000L / 30, 8)).isEqualTo("65353130");
    }

    @Test
    void base32RoundTrip() {
        String encoded = Base32.encode(RFC_KEY);
        assertThat(encoded).isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        assertThat(Base32.decode(encoded)).isEqualTo(RFC_KEY);
    }

    @Test
    void verifyAcceptsCurrentAndAdjacentStepsAndRejectsOthers() {
        Instant now = Instant.parse("2026-01-01T00:00:15Z");
        TotpService totp = new TotpService(Clock.fixed(now, ZoneOffset.UTC));
        String secret = totp.generateSecret();
        byte[] key = Base32.decode(secret);
        long step = now.getEpochSecond() / 30;

        assertThat(totp.verify(secret, TotpService.generate(key, step, 6), null)).hasValue(step);
        assertThat(totp.verify(secret, TotpService.generate(key, step - 1, 6), null)).hasValue(step - 1);
        assertThat(totp.verify(secret, TotpService.generate(key, step + 1, 6), null)).hasValue(step + 1);
        assertThat(totp.verify(secret, TotpService.generate(key, step + 3, 6), null)).isEmpty();
        assertThat(totp.verify(secret, "12345", null)).isEmpty();
        assertThat(totp.verify(secret, "abcdef", null)).isEmpty();
    }

    @Test
    void verifyRejectsReplayOfAlreadyUsedStep() {
        Instant now = Instant.parse("2026-01-01T00:00:15Z");
        TotpService totp = new TotpService(Clock.fixed(now, ZoneOffset.UTC));
        String secret = totp.generateSecret();
        long step = now.getEpochSecond() / 30;
        String code = TotpService.generate(Base32.decode(secret), step, 6);

        assertThat(totp.verify(secret, code, step)).isEmpty();
        assertThat(totp.verify(secret, code, step - 1)).hasValue(step);
    }

    @Test
    void otpAuthUriContainsIssuerAndSecret() {
        TotpService totp = new TotpService(Clock.systemUTC());
        String uri = totp.otpAuthUri("Company ERP Pro", "a@b.vn", "ABC");
        assertThat(uri).startsWith("otpauth://totp/Company%20ERP%20Pro:a%40b.vn?secret=ABC&issuer=Company%20ERP%20Pro");
    }
}
