package com.company.erp.modules.access;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import com.company.erp.modules.identity.domain.UserAccount;
import com.company.erp.support.IntegrationTest;

import tools.jackson.databind.JsonNode;

/** Company creation, branches, members, roles, permission enforcement and audit trail. */
class CompanyRbacIT extends IntegrationTest {

    private Client owner;
    private UUID companyId;

    @BeforeEach
    void setUpCompany() throws Exception {
        Client admin = loginNew("owner", true);
        companyId = createCompany(admin, "Công ty RBAC");
        owner = admin.in(companyId);
    }

    private UUID roleId(String code) throws Exception {
        for (JsonNode r : body(owner.get("/api/v1/roles"))) {
            if (r.get("code").asString().equals(code)) return UUID.fromString(r.get("id").asString());
        }
        throw new IllegalStateException("role not found " + code);
    }

    /** Adds a brand-new user with the given role assignments and returns a logged-in client for them. */
    private Client addMember(String prefix, List<Map<String, Object>> roles) throws Exception {
        String email = unique(prefix) + "@erp.test";
        MvcResult r = owner.post("/api/v1/members", Map.of("email", email, "fullName", "Member " + prefix,
                "initialPassword", "Initial-passw0rd-1", "roles", roles));
        assertThat(status(r)).as(r.getResponse().getContentAsString()).isEqualTo(201);
        UserAccount u = userRepository.findByEmail(email).orElseThrow();
        assertThat(u.isMustChangePassword()).isTrue();
        u.changePassword(passwordEncoder.encode(PASSWORD), false);
        userRepository.save(u);
        return login(u).in(companyId);
    }

    private UUID createBranch(Client c, String code) throws Exception {
        MvcResult r = c.post("/api/v1/branches", Map.of("code", code, "name", "Chi nhánh " + code));
        assertThat(status(r)).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return UUID.fromString(body(r).get("id").asString());
    }

    @Test
    void onlySuperAdminCanCreateCompanies() throws Exception {
        Client plain = loginNew("plain", false);
        MvcResult r = plain.post("/api/v1/companies", Map.of("code", unique("X").replace("-", ""), "name", "X"));
        assertThat(status(r)).isEqualTo(403);
    }

    @Test
    void companyCodeMustBeUnique() throws Exception {
        String code = unique("DUP").replace("-", "");
        assertThat(status(owner.post("/api/v1/companies", Map.of("code", code, "name", "A")))).isEqualTo(201);
        MvcResult r = owner.post("/api/v1/companies", Map.of("code", code.toLowerCase(), "name", "B"));
        assertThat(status(r)).isEqualTo(409);
        assertThat(body(r).get("code").asString()).isEqualTo("COMPANY_CODE_TAKEN");
    }

    @Test
    void creatorBecomesOwnerWithSystemRolesProvisioned() throws Exception {
        Client nonSuperOwner = addMember("co-owner", List.of(Map.of("roleId", roleId("OWNER"))));
        JsonNode access = body(nonSuperOwner.get("/api/v1/me/access"));
        assertThat(access.get("superAdmin").asBoolean()).isFalse();
        List<String> perms = new ArrayList<>();
        access.get("permissions").forEach(p -> perms.add(p.asString()));
        assertThat(perms).contains("company:manage", "member:delete", "role:create", "audit:export");

        JsonNode roles = body(owner.get("/api/v1/roles"));
        assertThat(roles.size()).isEqualTo(13);
        List<String> codes = new ArrayList<>();
        roles.forEach(r -> codes.add(r.get("code").asString()));
        assertThat(codes).contains("OWNER", "CEO", "HR_MANAGER", "FINANCE_MANAGER", "ACCOUNTANT", "EMPLOYEE", "AUDITOR", "GUEST");
    }

    @Test
    void branchCrudWithOptimisticLockingAndUniqueCodes() throws Exception {
        UUID id = createBranch(owner, "HN");
        assertThat(status(owner.post("/api/v1/branches", Map.of("code", "hn", "name", "Dup")))).isEqualTo(409);

        JsonNode b = body(owner.get("/api/v1/branches/" + id));
        long version = b.get("version").asLong();
        MvcResult upd = owner.put("/api/v1/branches/" + id, Map.of("code", "HN", "name", "Hà Nội", "version", version));
        assertThat(status(upd)).isEqualTo(200);
        assertThat(body(upd).get("name").asString()).isEqualTo("Hà Nội");

        MvcResult stale = owner.put("/api/v1/branches/" + id, Map.of("code", "HN", "name", "Stale", "version", version));
        assertThat(status(stale)).isEqualTo(409);
        assertThat(body(stale).get("code").asString()).isEqualTo("CONCURRENT_MODIFICATION");

        JsonNode page = body(owner.get("/api/v1/branches?q=hà&size=5"));
        assertThat(page.get("totalElements").asLong()).isEqualTo(1);
        assertThat(status(owner.get("/api/v1/branches?sort=password"))).isEqualTo(400);

        assertThat(status(owner.delete("/api/v1/branches/" + id))).isEqualTo(204);
        assertThat(status(owner.get("/api/v1/branches/" + id))).isEqualTo(404);
    }

    @Test
    void employeeCanReadButNotManage() throws Exception {
        Client employee = addMember("employee", List.of(Map.of("roleId", roleId("EMPLOYEE"))));
        assertThat(status(employee.get("/api/v1/companies/current"))).isEqualTo(200);
        assertThat(status(employee.get("/api/v1/dashboard/summary"))).isEqualTo(200);

        MvcResult createBranch = employee.post("/api/v1/branches", Map.of("code", "X1", "name", "X"));
        assertThat(status(createBranch)).isEqualTo(403);
        assertThat(body(createBranch).get("code").asString()).isEqualTo("PERMISSION_DENIED");
        assertThat(status(employee.get("/api/v1/members"))).isEqualTo(403);
        assertThat(status(employee.get("/api/v1/roles"))).isEqualTo(403);
        assertThat(status(employee.get("/api/v1/audit-logs"))).isEqualTo(403);
        assertThat(status(employee.put("/api/v1/companies/current", Map.of()))).isEqualTo(400); // validation first
    }

    @Test
    void branchScopedRoleOnlyGrantsAccessToThatBranch() throws Exception {
        UUID a = createBranch(owner, "BA");
        UUID b = createBranch(owner, "BB");
        MvcResult role = owner.post("/api/v1/roles", Map.of("code", "BRANCH_EDITOR", "name", "Biên tập chi nhánh",
                "permissions", List.of("branch:read", "branch:update")));
        assertThat(status(role)).isEqualTo(201);
        UUID roleId = UUID.fromString(body(role).get("id").asString());

        Client editor = addMember("branch-editor", List.of(Map.of("roleId", roleId, "scopeType", "BRANCH", "scopeId", a)));
        assertThat(status(editor.get("/api/v1/branches/" + a))).isEqualTo(200);
        assertThat(status(editor.get("/api/v1/branches/" + b))).isEqualTo(403);
        JsonNode list = body(editor.get("/api/v1/branches"));
        assertThat(list.get("totalElements").asLong()).isEqualTo(1);
        assertThat(list.get("items").get(0).get("id").asString()).isEqualTo(a.toString());

        long v = body(editor.get("/api/v1/branches/" + a)).get("version").asLong();
        assertThat(status(editor.put("/api/v1/branches/" + a, Map.of("code", "BA", "name", "A2", "version", v)))).isEqualTo(200);
        assertThat(status(editor.put("/api/v1/branches/" + b, Map.of("code", "BB", "name", "B2", "version", 0)))).isEqualTo(403);
        assertThat(status(editor.delete("/api/v1/branches/" + a))).isEqualTo(403);

        // Deleting the branch removes the scoped assignment
        assertThat(status(owner.delete("/api/v1/branches/" + a))).isEqualTo(204);
        assertThat(status(editor.get("/api/v1/branches"))).isEqualTo(403);
    }

    @Test
    void usersCannotGrantPermissionsTheyDoNotHold() throws Exception {
        Client hr = addMember("hr", List.of(Map.of("roleId", roleId("HR_MANAGER"))));
        MvcResult escalate = hr.post("/api/v1/members", Map.of("email", unique("x") + "@erp.test", "fullName", "X",
                "initialPassword", "Initial-passw0rd-1", "roles", List.of(Map.of("roleId", roleId("OWNER")))));
        assertThat(status(escalate)).isEqualTo(403);
        assertThat(body(escalate).get("code").asString()).isEqualTo("PRIVILEGE_ESCALATION");

        // HR can add a plain employee
        MvcResult ok = hr.post("/api/v1/members", Map.of("email", unique("emp") + "@erp.test", "fullName", "Emp",
                "initialPassword", "Initial-passw0rd-1", "roles", List.of(Map.of("roleId", roleId("EMPLOYEE")))));
        assertThat(status(ok)).isEqualTo(201);

        // HR cannot create roles at all
        assertThat(status(hr.post("/api/v1/roles", Map.of("code", "R1", "name", "R", "permissions", List.of())))).isEqualTo(403);
    }

    @Test
    void customRoleWithUnknownPermissionIsRejectedAndSystemRolesProtected() throws Exception {
        MvcResult bad = owner.post("/api/v1/roles", Map.of("code", "BAD", "name", "Bad", "permissions", List.of("spaceship:approve")));
        assertThat(status(bad)).isEqualTo(400);
        assertThat(body(bad).get("code").asString()).isEqualTo("UNKNOWN_PERMISSION");

        UUID ownerRole = roleId("OWNER");
        MvcResult immut = owner.put("/api/v1/roles/" + ownerRole, Map.of("code", "OWNER", "name", "x", "permissions", List.of(), "version", 0));
        assertThat(status(immut)).isEqualTo(422);
        assertThat(status(owner.delete("/api/v1/roles/" + roleId("EMPLOYEE")))).isEqualTo(422);

        MvcResult custom = owner.post("/api/v1/roles", Map.of("code", "TEMP", "name", "Temp", "permissions", List.of("company:read")));
        UUID tempId = UUID.fromString(body(custom).get("id").asString());
        addMember("temp", List.of(Map.of("roleId", tempId)));
        assertThat(status(owner.delete("/api/v1/roles/" + tempId))).isEqualTo(409);
    }

    @Test
    void companyMustKeepAnActiveOwner() throws Exception {
        JsonNode me = body(owner.get("/api/v1/members?q=owner")).get("items").get(0);
        String membershipId = me.get("id").asString();
        long version = me.get("version").asLong();

        assertThat(status(owner.delete("/api/v1/members/" + membershipId))).isEqualTo(400);
        MvcResult demote = owner.put("/api/v1/members/" + membershipId + "/roles",
                Map.of("roles", List.of(Map.of("roleId", roleId("EMPLOYEE"))), "version", version));
        assertThat(status(demote)).isEqualTo(422);
        assertThat(body(demote).get("code").asString()).isEqualTo("LAST_OWNER");
    }

    @Test
    void memberSuspensionRevokesCompanyAccessImmediately() throws Exception {
        Client employee = addMember("suspend", List.of(Map.of("roleId", roleId("EMPLOYEE"))));
        assertThat(status(employee.get("/api/v1/companies/current"))).isEqualTo(200);

        JsonNode m = body(owner.get("/api/v1/members?q=suspend")).get("items").get(0);
        MvcResult r = owner.patch("/api/v1/members/" + m.get("id").asString(),
                Map.of("status", "SUSPENDED", "version", m.get("version").asLong()));
        assertThat(status(r)).isEqualTo(200);
        MvcResult denied = employee.get("/api/v1/companies/current");
        assertThat(status(denied)).isEqualTo(403);
        assertThat(body(denied).get("code").asString()).isEqualTo("COMPANY_ACCESS_DENIED");
    }

    @Test
    void companyProfileUpdateUsesOptimisticLockingAndRequireMfaPolicyIsEnforced() throws Exception {
        Client employee = addMember("mfa-policy", List.of(Map.of("roleId", roleId("EMPLOYEE"))));
        JsonNode c = body(owner.get("/api/v1/companies/current"));
        Map<String, Object> update = new java.util.HashMap<>(Map.of("name", "Công ty RBAC mới", "baseCurrency", "USD",
                "timezone", "Asia/Ho_Chi_Minh", "defaultLocale", "vi", "fiscalYearStartMonth", 4, "requireMfa", false,
                "version", c.get("version").asLong()));
        MvcResult ok = owner.put("/api/v1/companies/current", update);
        assertThat(status(ok)).as(ok.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(body(ok).get("baseCurrency").asString()).isEqualTo("USD");

        MvcResult stale = owner.put("/api/v1/companies/current", update);
        assertThat(status(stale)).isEqualTo(409);

        update.put("version", body(ok).get("version").asLong());
        update.put("baseCurrency", "XXZ");
        assertThat(status(owner.put("/api/v1/companies/current", update))).isEqualTo(400);
        update.put("timezone", "Mars/Olympus");
        update.put("baseCurrency", "USD");
        assertThat(status(owner.put("/api/v1/companies/current", update))).isEqualTo(400);

        // Enforce MFA company-wide: members (including the super admin without MFA) are blocked until enrolled
        update.put("timezone", "Asia/Ho_Chi_Minh");
        update.put("requireMfa", true);
        assertThat(status(owner.put("/api/v1/companies/current", update))).isEqualTo(200);
        MvcResult blocked = employee.get("/api/v1/companies/current");
        assertThat(status(blocked)).isEqualTo(403);
        assertThat(body(blocked).get("code").asString()).isEqualTo("MFA_REQUIRED_BY_COMPANY");
        assertThat(status(owner.get("/api/v1/companies/current"))).isEqualTo(403);
        // Account endpoints stay reachable so users can enrol
        assertThat(status(employee.in(null).post("/api/v1/account/mfa/setup", null))).isEqualTo(200);
    }

    @Test
    void auditTrailRecordsActionsAndCanBeExported() throws Exception {
        createBranch(owner, "AU");
        JsonNode logs = body(owner.get("/api/v1/audit-logs?action=branch."));
        assertThat(logs.get("totalElements").asLong()).isGreaterThanOrEqualTo(1);
        JsonNode entry = logs.get("items").get(0);
        assertThat(entry.get("action").asString()).isEqualTo("branch.created");
        assertThat(entry.get("actorEmail").asString()).contains("owner");

        JsonNode all = body(owner.get("/api/v1/audit-logs?size=100"));
        List<String> actions = new ArrayList<>();
        all.get("items").forEach(i -> actions.add(i.get("action").asString()));
        assertThat(actions).contains("company.created", "branch.created");

        MvcResult csv = owner.get("/api/v1/audit-logs/export");
        assertThat(status(csv)).isEqualTo(200);
        assertThat(csv.getResponse().getContentType()).startsWith("text/csv");
        assertThat(csv.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                .contains("created_at,action").contains("branch.created");
    }

    @Test
    void dashboardShowsRealCountsOnly() throws Exception {
        createBranch(owner, "D1");
        addMember("dash", List.of(Map.of("roleId", roleId("EMPLOYEE"))));
        JsonNode s = body(owner.get("/api/v1/dashboard/summary"));
        assertThat(s.get("members").get("activeMembers").asLong()).isEqualTo(2);
        assertThat(s.get("branches").get("total").asLong()).isEqualTo(1);
        assertThat(s.get("members").get("roles").asLong()).isEqualTo(13);
        assertThat(s.get("recentActivity").size()).isGreaterThan(0);
    }
}
