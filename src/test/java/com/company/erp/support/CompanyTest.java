package com.company.erp.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.web.servlet.MvcResult;

import com.company.erp.modules.identity.domain.UserAccount;

import tools.jackson.databind.JsonNode;

/** Integration test base with a fresh company (super admin = owner) and helpers for HR/project fixtures. */
public abstract class CompanyTest extends IntegrationTest {

    protected Client owner;
    protected UUID companyId;

    public record Member(Client client, UUID userId) {
    }

    @BeforeEach
    void setUpCompany() throws Exception {
        Client admin = loginNew("owner", true);
        companyId = createCompany(admin, "Công ty " + getClass().getSimpleName());
        owner = admin.in(companyId);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    protected UUID roleId(String code) throws Exception {
        for (JsonNode r : body(owner.get("/api/v1/roles"))) {
            if (r.get("code").asString().equals(code)) return UUID.fromString(r.get("id").asString());
        }
        throw new IllegalStateException("role not found " + code);
    }

    protected Map<String, Object> companyRole(String code) throws Exception {
        return Map.of("roleId", roleId(code));
    }

    protected Map<String, Object> scopedRole(String code, String scopeType, UUID scopeId) throws Exception {
        return Map.of("roleId", roleId(code), "scopeType", scopeType, "scopeId", scopeId);
    }

    /** New company member with the given role assignments, logged in, initial password already changed. */
    protected Member addMember(String prefix, List<Map<String, Object>> roles) throws Exception {
        String email = unique(prefix) + "@erp.test";
        MvcResult r = owner.post("/api/v1/members", Map.of("email", email, "fullName", "Member " + prefix,
                "initialPassword", "Initial-passw0rd-1", "roles", roles));
        assertThat(status(r)).as(r.getResponse().getContentAsString()).isEqualTo(201);
        UserAccount u = userRepository.findByEmail(email).orElseThrow();
        u.changePassword(passwordEncoder.encode(PASSWORD), false);
        userRepository.save(u);
        return new Member(login(u).in(companyId), u.getId());
    }

    protected UUID createDepartment(String code, UUID parentId) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("code", code, "name", "Phòng " + code));
        if (parentId != null) body.put("parentId", parentId);
        MvcResult r = owner.post("/api/v1/departments", body);
        assertThat(status(r)).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return id(r);
    }

    protected UUID createEmployee(String code, UUID departmentId, UUID userId) throws Exception {
        return createEmployee(owner, code, departmentId, userId, "2026-01-01");
    }

    protected UUID createEmployee(Client as, String code, UUID departmentId, UUID userId, String hireDate) throws Exception {
        Map<String, Object> work = new HashMap<>(Map.of("code", code, "fullName", "Nhân viên " + code, "hireDate", hireDate));
        if (departmentId != null) work.put("departmentId", departmentId);
        if (userId != null) work.put("userId", userId);
        MvcResult r = as.post("/api/v1/employees", Map.of("work", work));
        assertThat(status(r)).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return UUID.fromString(body(r).get("employee").get("id").asString());
    }

    protected UUID id(MvcResult r) throws Exception {
        return UUID.fromString(body(r).get("id").asString());
    }

    protected String code(MvcResult r) throws Exception {
        JsonNode c = body(r).get("code");
        return c == null ? null : c.asString();
    }
}
