package com.company.erp.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.company.erp.modules.identity.domain.UserAccount;
import com.company.erp.modules.identity.repository.UserAccountRepository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base for full-stack integration tests: real PostgreSQL + Redis (Testcontainers), real Spring
 * Security filter chain, Spring Session and Flyway migrations. Each test uses unique data, so tests are
 * independent without truncating tables (audit logs are append-only by design).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
public abstract class IntegrationTest {

    public static final String PASSWORD = "Str0ng-Test-Passw0rd";

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected JsonMapper json;
    @Autowired
    protected UserAccountRepository userRepository;
    @Autowired
    protected PasswordEncoder passwordEncoder;
    @Autowired
    protected MutableClock clock;

    @AfterEach
    void resetSecurityContext() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    /** Authenticated API client bound to one session cookie and optional active company. */
    public final class Client {
        public final Cookie session;
        public final UUID userId;
        public UUID companyId;

        Client(Cookie session, UUID userId) {
            this.session = session;
            this.userId = userId;
        }

        public Client in(UUID company) {
            Client c = new Client(session, userId);
            c.companyId = company;
            return c;
        }

        private MockHttpServletRequestBuilder prepare(MockHttpServletRequestBuilder b, Object body) throws Exception {
            b.cookie(session).with(realCsrf()).contentType(MediaType.APPLICATION_JSON);
            if (companyId != null) b.header("X-Company-Id", companyId.toString());
            if (body != null) b.content(json.writeValueAsString(body));
            return b;
        }

        public MvcResult get(String url) throws Exception {
            return mvc.perform(prepare(MockMvcRequestBuildersHolder.get(url), null)).andReturn();
        }

        public MvcResult post(String url, Object body) throws Exception {
            return mvc.perform(prepare(MockMvcRequestBuildersHolder.post(url), body)).andReturn();
        }

        /** multipart/form-data with one file and text fields. */
        public MvcResult upload(String url, byte[] file, Map<String, String> fields) throws Exception {
            var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(url)
                    .file(new org.springframework.mock.web.MockMultipartFile("file", "f.xlsx", null, file));
            fields.forEach((k, v) -> request.param(k, v));
            return mvc.perform(request.cookie(session).header("X-Company-Id", companyId).with(realCsrf())).andReturn();
        }

        public MvcResult put(String url, Object body) throws Exception {
            return mvc.perform(prepare(MockMvcRequestBuildersHolder.put(url), body)).andReturn();
        }

        public MvcResult patch(String url, Object body) throws Exception {
            return mvc.perform(prepare(MockMvcRequestBuildersHolder.patch(url), body)).andReturn();
        }

        public MvcResult delete(String url) throws Exception {
            return mvc.perform(prepare(MockMvcRequestBuildersHolder.delete(url), null)).andReturn();
        }
    }

    private static final class MockMvcRequestBuildersHolder {
        static MockHttpServletRequestBuilder get(String u) { return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(u); }
        static MockHttpServletRequestBuilder post(String u) { return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(u); }
        static MockHttpServletRequestBuilder put(String u) { return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(u); }
        static MockHttpServletRequestBuilder patch(String u) { return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(u); }
        static MockHttpServletRequestBuilder delete(String u) { return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(u); }
    }

    protected static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /** Creates an active account directly (no password change required). */
    protected UserAccount createUser(String emailPrefix, boolean superAdmin) {
        UserAccount u = new UserAccount(unique(emailPrefix) + "@erp.test", "Test " + emailPrefix,
                passwordEncoder.encode(PASSWORD));
        if (superAdmin) u.grantSuperAdmin();
        return userRepository.save(u);
    }

    private static final String XSRF = UUID.randomUUID().toString();

    /**
     * Double-submit CSRF exactly as the browser does it (XSRF-TOKEN cookie + X-XSRF-TOKEN header). We do not
     * use spring-security-test's csrf() because it permanently replaces the filter's token repository.
     */
    protected static org.springframework.test.web.servlet.request.RequestPostProcessor realCsrf() {
        return req -> {
            java.util.List<Cookie> all = new java.util.ArrayList<>();
            if (req.getCookies() != null) all.addAll(java.util.List.of(req.getCookies()));
            all.add(new Cookie("XSRF-TOKEN", XSRF));
            req.setCookies(all.toArray(Cookie[]::new));
            req.addHeader("X-XSRF-TOKEN", XSRF);
            return req;
        };
    }

    protected MvcResult rawLogin(String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").with(realCsrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password)))).andReturn();
    }

    /** Sends the same request from several threads at once. */
    protected java.util.List<MvcResult> atOnce(int times, java.util.concurrent.Callable<MvcResult> request) throws Exception {
        var barrier = new java.util.concurrent.CyclicBarrier(times);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(times)) {
            var running = new java.util.ArrayList<java.util.concurrent.Future<MvcResult>>();
            for (int i = 0; i < times; i++) {
                running.add(pool.submit(() -> {
                    barrier.await();
                    return request.call();
                }));
            }
            var results = new java.util.ArrayList<MvcResult>();
            for (var f : running) results.add(f.get(60, java.util.concurrent.TimeUnit.SECONDS));
            return results;
        }
    }

    protected Client login(UserAccount user) throws Exception {
        MvcResult r = rawLogin(user.getEmail(), PASSWORD);
        if (r.getResponse().getStatus() != 200) {
            throw new IllegalStateException("login failed: " + r.getResponse().getContentAsString());
        }
        return new Client(r.getResponse().getCookie("ERP_SESSION"), user.getId());
    }

    protected Client clientFor(Cookie session, UserAccount user) {
        return new Client(session, user.getId());
    }

    protected Client loginNew(String prefix, boolean superAdmin) throws Exception {
        return login(createUser(prefix, superAdmin));
    }

    protected JsonNode body(MvcResult r) throws Exception {
        String s = r.getResponse().getContentAsString();
        return s.isEmpty() ? json.createObjectNode() : json.readTree(s);
    }

    protected int status(MvcResult r) {
        return r.getResponse().getStatus();
    }

    /** Super admin creates a company and returns its id; the given owner client becomes owner. */
    protected UUID createCompany(Client creator, String name) throws Exception {
        MvcResult r = creator.post("/api/v1/companies", Map.of("code", unique("C").replace("-", ""), "name", name));
        if (status(r) != 201) throw new IllegalStateException("create company failed: " + r.getResponse().getContentAsString());
        return UUID.fromString(body(r).get("id").asString());
    }
}
