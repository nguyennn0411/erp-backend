package com.company.erp.modules.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.Map;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.company.erp.modules.identity.domain.UserAccount;
import com.company.erp.support.IntegrationTest;

class AuthenticationIT extends IntegrationTest {

    @Test
    void loginCreatesHttpOnlySessionAndExposesNoSecrets() throws Exception {
        UserAccount user = createUser("login", false);
        MvcResult r = rawLogin(user.getEmail(), PASSWORD);
        assertThat(status(r)).isEqualTo(200);
        assertThat(body(r).get("status").asString()).isEqualTo("AUTHENTICATED");
        Cookie cookie = r.getResponse().getCookie("ERP_SESSION");
        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(r.getResponse().getHeader("Set-Cookie")).contains("SameSite=Lax");

        Client c = login(user);
        MvcResult me = c.get("/api/v1/account");
        assertThat(status(me)).isEqualTo(200);
        String json = me.getResponse().getContentAsString();
        assertThat(json).contains(user.getEmail()).doesNotContain("passwordHash").doesNotContain("$2a$")
                .doesNotContain("mfaSecret");
    }

    @Test
    void sessionEndpointReportsAnonymousWithout401() throws Exception {
        MvcResult r = mvc.perform(get("/api/v1/auth/session")).andReturn();
        assertThat(status(r)).isEqualTo(200);
        assertThat(body(r).get("authenticated").asBoolean()).isFalse();
    }

    @Test
    void protectedEndpointsRequireAuthentication() throws Exception {
        MvcResult r = mvc.perform(get("/api/v1/account")).andReturn();
        assertThat(status(r)).isEqualTo(401);
        assertThat(body(r).get("code").asString()).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void wrongPasswordIsRejectedGenericallyAndLocksAccountAfterFiveAttempts() throws Exception {
        UserAccount user = createUser("lock", false);
        for (int i = 0; i < 5; i++) {
            MvcResult r = rawLogin(user.getEmail(), "Wrong-password-123");
            assertThat(status(r)).isEqualTo(401);
            assertThat(body(r).get("code").asString()).isEqualTo("INVALID_CREDENTIALS");
        }
        MvcResult locked = rawLogin(user.getEmail(), PASSWORD);
        assertThat(status(locked)).isEqualTo(423);
        assertThat(body(locked).get("code").asString()).isEqualTo("ACCOUNT_LOCKED");
    }

    @Test
    void signingInFromSeveralPlacesAtOnceWorksEverywhere() throws Exception {
        UserAccount user = createUser("parallel", false);
        for (MvcResult r : atOnce(6, () -> rawLogin(user.getEmail(), PASSWORD))) {
            assertThat(status(r)).as(r.getResponse().getContentAsString()).isEqualTo(200);
            assertThat(status(clientFor(r.getResponse().getCookie("ERP_SESSION"), user).get("/api/v1/account"))).isEqualTo(200);
        }
    }

    @Test
    void simultaneousWrongPasswordsAllCountTowardsTheLock() throws Exception {
        UserAccount user = createUser("parallel-lock", false);
        for (MvcResult r : atOnce(5, () -> rawLogin(user.getEmail(), "Wrong-password-123"))) assertThat(status(r)).isEqualTo(401);
        assertThat(status(rawLogin(user.getEmail(), PASSWORD))).isEqualTo(423);
    }

    @Test
    void unknownEmailGetsSameResponseAsWrongPassword() throws Exception {
        MvcResult r = rawLogin(unique("nobody") + "@erp.test", PASSWORD);
        assertThat(status(r)).isEqualTo(401);
        assertThat(body(r).get("code").asString()).isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void loginAttemptsAreRateLimitedPerAccount() throws Exception {
        String email = unique("ratelimit") + "@erp.test";
        int limited = 0;
        for (int i = 0; i < 12; i++) {
            if (status(rawLogin(email, "whatever-123456")) == 429) limited++;
        }
        assertThat(limited).isGreaterThanOrEqualTo(2);
    }

    @Test
    void mutatingRequestsRequireCsrfToken() throws Exception {
        UserAccount user = createUser("csrf", false);
        String payload = json.writeValueAsString(Map.of("email", user.getEmail(), "password", PASSWORD));

        MvcResult noToken = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andReturn();
        assertThat(status(noToken)).isEqualTo(403);

        // Real double-submit flow as the browser performs it
        MvcResult csrfResponse = mvc.perform(get("/api/v1/auth/csrf")).andReturn();
        Cookie xsrf = csrfResponse.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).isNotNull();
        assertThat(xsrf.isHttpOnly()).isFalse();
        MvcResult ok = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(payload)
                .cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue())).andReturn();
        assertThat(status(ok)).isEqualTo(200);

        MvcResult wrongToken = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(payload)
                .cookie(xsrf).header("X-XSRF-TOKEN", "forged")).andReturn();
        assertThat(status(wrongToken)).isEqualTo(403);
    }

    @Test
    void logoutInvalidatesTheSession() throws Exception {
        Client c = loginNew("logout", false);
        assertThat(status(c.post("/api/v1/auth/logout", null))).isEqualTo(204);
        assertThat(status(c.get("/api/v1/account"))).isEqualTo(401);
    }

    @Test
    void mustChangePasswordBlocksOtherApisUntilChanged() throws Exception {
        UserAccount user = createUser("mustchange", false);
        user.changePassword(user.getPasswordHash(), true);
        userRepository.save(user);
        Client c = login(user);

        MvcResult blocked = c.get("/api/v1/me/companies");
        assertThat(status(blocked)).isEqualTo(403);
        assertThat(body(blocked).get("code").asString()).isEqualTo("PASSWORD_CHANGE_REQUIRED");

        MvcResult weak = c.post("/api/v1/account/password", Map.of("currentPassword", PASSWORD, "newPassword", "short"));
        assertThat(status(weak)).isEqualTo(400);

        MvcResult changed = c.post("/api/v1/account/password",
                Map.of("currentPassword", PASSWORD, "newPassword", "Brand-new-passw0rd-2026"));
        assertThat(status(changed)).isEqualTo(204);
        assertThat(status(c.get("/api/v1/me/companies"))).isEqualTo(200);
    }

    @Test
    void changingPasswordRevokesOtherSessions() throws Exception {
        UserAccount user = createUser("revoke", false);
        Client a = login(user);
        Client b = login(user);
        assertThat(status(b.get("/api/v1/account"))).isEqualTo(200);

        assertThat(status(a.post("/api/v1/account/password",
                Map.of("currentPassword", PASSWORD, "newPassword", "Another-passw0rd-2026")))).isEqualTo(204);

        assertThat(status(a.get("/api/v1/account"))).isEqualTo(200);
        assertThat(status(b.get("/api/v1/account"))).isEqualTo(401);
    }

    @Test
    void superAdminCanDisableUserWhichRevokesSessionsAndBlocksLogin() throws Exception {
        Client admin = loginNew("admin", true);
        UserAccount victim = createUser("disabled", false);
        Client victimSession = login(victim);

        MvcResult r = admin.patch("/api/v1/admin/users/" + victim.getId() + "/status", Map.of("status", "DISABLED"));
        assertThat(status(r)).isEqualTo(200);
        assertThat(status(victimSession.get("/api/v1/account"))).isEqualTo(401);
        MvcResult login = rawLogin(victim.getEmail(), PASSWORD);
        assertThat(status(login)).isEqualTo(403);
        assertThat(body(login).get("code").asString()).isEqualTo("ACCOUNT_DISABLED");
    }

    @Test
    void platformAdministrationIsRestrictedToSuperAdmins() throws Exception {
        Client user = loginNew("plain", false);
        MvcResult r = user.get("/api/v1/admin/users");
        assertThat(status(r)).isEqualTo(403);
    }

    @Test
    void bootstrapAdminIsCreatedFromEnvironmentAndMustChangePassword() {
        var admin = userRepository.findByEmail("bootstrap-admin@erp.test").orElseThrow();
        assertThat(admin.isSuperAdmin()).isTrue();
        assertThat(admin.isMustChangePassword()).isTrue();
        assertThat(admin.getPasswordHash()).doesNotContain("Bootstrap-Pass-2026");
    }

    @Test
    void validationErrorsUseProblemDetailsWithFieldErrors() throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/auth/login").with(realCsrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"not-an-email\",\"password\":\"\"}")).andReturn();
        assertThat(status(r)).isEqualTo(400);
        assertThat(r.getResponse().getContentType()).contains("application/problem+json");
        assertThat(body(r).get("code").asString()).isEqualTo("VALIDATION_FAILED");
        assertThat(body(r).get("errors").size()).isEqualTo(2);
    }
}
