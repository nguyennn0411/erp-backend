package com.company.erp.modules.identity.application;

import java.time.Clock;

/** Test helper exposing TOTP generation for a given clock. */
public final class TotpTestSupport {

    private TotpTestSupport() {
    }

    public static String code(String base32Secret, Clock clock) {
        return TotpService.generate(Base32.decode(base32Secret), clock.instant().getEpochSecond() / TotpService.STEP_SECONDS,
                TotpService.DIGITS);
    }
}
