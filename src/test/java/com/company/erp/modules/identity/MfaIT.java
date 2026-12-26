package com.company.erp.modules.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.company.erp.modules.identity.application.TotpTestSupport;
import com.company.erp.modules.identity.domain.UserAccount;
import com.company.erp.support.IntegrationTest;

class MfaIT extends IntegrationTest {

    record Enrolled(UserAccount user, String secret, List<String> recoveryCodes) {
    }

    private Enrolled enroll(String prefix) throws Exception {
        UserAccount user = createUser(prefix, false);
        Client c = login(user);
        MvcResult setup = c.post("/api/v1/account/mfa/setup", null);
        assertThat(status(setup)).isEqualTo(200);
        String secret = body(setup).get("secret").asString();
        assertThat(body(setup).get("otpauthUri").asString()).startsWith("otpauth://totp/").contains("secret=" + secret);

        MvcResult bad = c.post("/api/v1/account/mfa/enable", Map.of("code", "000000"));
        assertThat(status(bad)).isEqualTo(400);

        MvcResult enabled = c.post("/api/v1/account/mfa/enable", Map.of("code", TotpTestSupport.code(secret, clock)));
        assertThat(status(enabled)).isEqualTo(200);
        List<String> codes = new ArrayList<>();
        body(enabled).get("recoveryCodes").forEach(n -> codes.add(n.asString()));
        assertThat(codes).hasSize(10).allMatch(s -> s.matches("[A-Z2-9]{5}-[A-Z2-9]{5}"));
        clock.advance(Duration.ofSeconds(30)); // next login needs a fresh TOTP step (replay protection)
        return new Enrolled(user, secret, codes);
    }

    private MvcResult passwordStep(String email) throws Exception {
        MvcResult r = rawLogin(email, PASSWORD);
        assertThat(status(r)).isEqualTo(200);
        return r;
    }

    private MvcResult verify(Cookie session, Map<String, String> payload) throws Exception {
        var b = post("/api/v1/auth/mfa/verify").with(realCsrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(payload));
        if (session != null) b.cookie(session);
        return mvc.perform(b).andReturn();
    }

    @Test
    void secretIsStoredEncrypted() throws Exception {
        Enrolled e = enroll("mfa-enc");
        UserAccount stored = userRepository.findById(e.user().getId()).orElseThrow();
        assertThat(stored.isMfaEnabled()).isTrue();
        assertThat(stored.getMfaSecretEnc()).startsWith("v1:").doesNotContain(e.secret());
    }

    @Test
    void oneCodeSentTwiceAtOnceSignsInOnlyOnce() throws Exception {
        Enrolled e = enroll("mfa-parallel");
        var sessions = new java.util.concurrent.ConcurrentLinkedQueue<Cookie>();
        for (int i = 0; i < 3; i++) sessions.add(passwordStep(e.user().getEmail()).getResponse().getCookie("ERP_SESSION"));
        String code = TotpTestSupport.code(e.secret(), clock);
        assertThat(atOnce(3, () -> verify(sessions.poll(), Map.of("code", code)))).extracting(this::status).containsExactlyInAnyOrder(200, 401, 401);
    }

    @Test
    void loginRequiresSecondFactorAndRotatesSessionId() throws Exception {
        Enrolled e = enroll("mfa-login");
        MvcResult step1 = passwordStep(e.user().getEmail());
        assertThat(body(step1).get("status").asString()).isEqualTo("MFA_REQUIRED");
        assertThat(body(step1).get("user").isNull()).isTrue();
        Cookie pending = step1.getResponse().getCookie("ERP_SESSION");
        assertThat(pending).isNotNull();

        // pending session is NOT authenticated
        MvcResult blocked = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/v1/account").cookie(pending)).andReturn();
        assertThat(status(blocked)).isEqualTo(401);

        MvcResult wrong = verify(pending, Map.of("code", "123456"));
        assertThat(status(wrong)).isEqualTo(401);
        assertThat(body(wrong).get("code").asString()).isEqualTo("MFA_INVALID_CODE");

        String code = TotpTestSupport.code(e.secret(), clock);
        MvcResult ok = verify(pending, Map.of("code", code));
        assertThat(status(ok)).isEqualTo(200);
        assertThat(body(ok).get("status").asString()).isEqualTo("AUTHENTICATED");
        Cookie authenticated = ok.getResponse().getCookie("ERP_SESSION");
        assertThat(authenticated).isNotNull();
        assertThat(authenticated.getValue()).isNotEqualTo(pending.getValue()); // session fixation protection

        // Replay of the same code in a new login is rejected
        MvcResult again = passwordStep(e.user().getEmail());
        MvcResult replay = verify(again.getResponse().getCookie("ERP_SESSION"), Map.of("code", code));
        assertThat(status(replay)).isEqualTo(401);
    }

    @Test
    void verifyWithoutPendingLoginIsRejected() throws Exception {
        MvcResult r = verify(null, Map.of("code", "123456"));
        assertThat(status(r)).isEqualTo(401);
        assertThat(body(r).get("code").asString()).isEqualTo("MFA_SESSION_EXPIRED");
    }

    @Test
    void tooManyWrongCodesInvalidatesPendingLogin() throws Exception {
        Enrolled e = enroll("mfa-brute");
        Cookie pending = passwordStep(e.user().getEmail()).getResponse().getCookie("ERP_SESSION");
        for (int i = 0; i < 5; i++) {
            assertThat(status(verify(pending, Map.of("code", "111111")))).isEqualTo(401);
        }
        MvcResult r = verify(pending, Map.of("code", TotpTestSupport.code(e.secret(), clock)));
        assertThat(status(r)).isEqualTo(401);
        assertThat(body(r).get("code").asString()).isEqualTo("MFA_TOO_MANY_ATTEMPTS");
    }

    @Test
    void recoveryCodeWorksExactlyOnce() throws Exception {
        Enrolled e = enroll("mfa-recovery");
        String rc = e.recoveryCodes().get(0);

        Cookie p1 = passwordStep(e.user().getEmail()).getResponse().getCookie("ERP_SESSION");
        assertThat(status(verify(p1, Map.of("recoveryCode", rc.toLowerCase())))).isEqualTo(200);

        Cookie p2 = passwordStep(e.user().getEmail()).getResponse().getCookie("ERP_SESSION");
        assertThat(status(verify(p2, Map.of("recoveryCode", rc)))).isEqualTo(401);
    }

    @Test
    void disablingMfaRequiresPasswordAndCurrentCode() throws Exception {
        Enrolled e = enroll("mfa-disable");
        Cookie pending = passwordStep(e.user().getEmail()).getResponse().getCookie("ERP_SESSION");
        MvcResult ok = verify(pending, Map.of("code", TotpTestSupport.code(e.secret(), clock)));
        Client c = new SessionClientFactory().from(ok, e.user());
        clock.advance(Duration.ofSeconds(30));

        assertThat(status(c.post("/api/v1/account/mfa/disable",
                Map.of("password", "Wrong-passw0rd-xx", "code", TotpTestSupport.code(e.secret(), clock))))).isEqualTo(400);
        assertThat(status(c.post("/api/v1/account/mfa/disable",
                Map.of("password", PASSWORD, "code", TotpTestSupport.code(e.secret(), clock))))).isEqualTo(204);
        assertThat(userRepository.findById(e.user().getId()).orElseThrow().isMfaEnabled()).isFalse();
        assertThat(body(rawLogin(e.user().getEmail(), PASSWORD)).get("status").asString()).isEqualTo("AUTHENTICATED");
    }

    /** Builds a client from an MFA verification response. */
    private final class SessionClientFactory {
        Client from(MvcResult verified, UserAccount user) throws Exception {
            return clientFor(verified.getResponse().getCookie("ERP_SESSION"), user);
        }
    }
}
