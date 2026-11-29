package com.company.erp.modules.access;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import com.company.erp.support.IntegrationTest;

import tools.jackson.databind.JsonNode;

/**
 * Tenant isolation: a user of company A must never read or modify data of company B, whether by
 * switching the company header, guessing ids (IDOR) or referencing foreign ids inside payloads.
 */
class TenantIsolationIT extends IntegrationTest {

    private Client ownerA;
    private Client ownerB;
    private UUID companyA;
    private UUID companyB;
    private UUID branchB;

    @BeforeEach
    void setUp() throws Exception {
        Client admin = loginNew("platform", true);
        companyA = createCompany(admin, "Company A");
        companyB = createCompany(admin, "Company B");

        ownerA = addOwner(admin.in(companyA), "owner-a");
        ownerB = addOwner(admin.in(companyB), "owner-b");
        MvcResult b = ownerB.post("/api/v1/branches", Map.of("code", "SECRET", "name", "Chi nhánh bí mật B"));
        assertThat(status(b)).isEqualTo(201);
        branchB = UUID.fromString(body(b).get("id").asString());
    }

    private Client addOwner(Client adminInCompany, String prefix) throws Exception {
        var user = createUser(prefix, false);
        UUID ownerRole = null;
        for (JsonNode r : body(adminInCompany.get("/api/v1/roles"))) {
            if (r.get("code").asString().equals("OWNER")) ownerRole = UUID.fromString(r.get("id").asString());
        }
        MvcResult r = adminInCompany.post("/api/v1/members", Map.of("email", user.getEmail(),
                "roles", List.of(Map.of("roleId", ownerRole))));
        assertThat(status(r)).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return login(user).in(adminInCompany.companyId);
    }

    @Test
    void switchingHeaderToForeignCompanyIsDenied() throws Exception {
        Client aInB = ownerA.in(companyB);
        for (String url : List.of("/api/v1/companies/current", "/api/v1/branches", "/api/v1/members", "/api/v1/roles",
                "/api/v1/audit-logs", "/api/v1/dashboard/summary", "/api/v1/me/access")) {
            MvcResult r = aInB.get(url);
            assertThat(status(r)).as(url).isEqualTo(403);
            assertThat(body(r).get("code").asString()).as(url).isEqualTo("COMPANY_ACCESS_DENIED");
        }
        assertThat(status(aInB.post("/api/v1/branches", Map.of("code", "HACK", "name", "x")))).isEqualTo(403);
    }

    @Test
    void foreignIdsResolveToNotFoundInOwnCompany() throws Exception {
        assertThat(status(ownerA.get("/api/v1/branches/" + branchB))).isEqualTo(404);
        assertThat(status(ownerA.put("/api/v1/branches/" + branchB, Map.of("code", "SECRET", "name", "pwned", "version", 0))))
                .isEqualTo(404);
        assertThat(status(ownerA.delete("/api/v1/branches/" + branchB))).isEqualTo(404);
        assertThat(body(ownerB.get("/api/v1/branches/" + branchB)).get("name").asString()).isEqualTo("Chi nhánh bí mật B");

        String memberOfB = body(ownerB.get("/api/v1/members")).get("items").get(0).get("id").asString();
        assertThat(status(ownerA.get("/api/v1/members/" + memberOfB))).isEqualTo(404);
        assertThat(status(ownerA.delete("/api/v1/members/" + memberOfB))).isEqualTo(404);

        String roleOfB = body(ownerB.get("/api/v1/roles")).get(0).get("id").asString();
        assertThat(status(ownerA.get("/api/v1/roles/" + roleOfB))).isEqualTo(404);
        assertThat(status(ownerA.delete("/api/v1/roles/" + roleOfB))).isEqualTo(404);
    }

    @Test
    void foreignIdsInsidePayloadsAreRejected() throws Exception {
        String roleOfB = body(ownerB.get("/api/v1/roles")).get(0).get("id").asString();
        MvcResult r1 = ownerA.post("/api/v1/members", Map.of("email", unique("x") + "@erp.test", "fullName", "X",
                "initialPassword", "Initial-passw0rd-1", "roles", List.of(Map.of("roleId", roleOfB))));
        assertThat(status(r1)).isEqualTo(400);
        assertThat(body(r1).get("code").asString()).isEqualTo("UNKNOWN_ROLE");

        String employeeA = null;
        for (JsonNode r : body(ownerA.get("/api/v1/roles"))) {
            if (r.get("code").asString().equals("EMPLOYEE")) employeeA = r.get("id").asString();
        }
        MvcResult r2 = ownerA.post("/api/v1/members", Map.of("email", unique("y") + "@erp.test", "fullName", "Y",
                "initialPassword", "Initial-passw0rd-1",
                "roles", List.of(Map.of("roleId", employeeA, "scopeType", "BRANCH", "scopeId", branchB.toString()))));
        assertThat(status(r2)).isEqualTo(400);
        assertThat(body(r2).get("code").asString()).isEqualTo("INVALID_SCOPE");
    }

    @Test
    void companyListAndAuditLogsOnlyContainOwnTenant() throws Exception {
        List<String> companies = new ArrayList<>();
        body(ownerA.get("/api/v1/me/companies")).forEach(c -> companies.add(c.get("id").asString()));
        assertThat(companies).containsExactly(companyA.toString());

        JsonNode logs = body(ownerA.get("/api/v1/audit-logs?size=100"));
        logs.get("items").forEach(i -> assertThat(i.get("summary").asString()).doesNotContain("bí mật B"));
        assertThat(body(ownerA.get("/api/v1/branches")).get("totalElements").asLong()).isZero();
    }

    @Test
    void userInBothCompaniesSeesOnlyActiveCompanyData() throws Exception {
        var both = createUser("both", false);
        for (Client owner : List.of(ownerA, ownerB)) {
            String employee = null;
            for (JsonNode r : body(owner.get("/api/v1/roles"))) {
                if (r.get("code").asString().equals("WAREHOUSE_MANAGER")) employee = r.get("id").asString();
            }
            assertThat(status(owner.post("/api/v1/members", Map.of("email", both.getEmail(),
                    "roles", List.of(Map.of("roleId", employee)))))).isEqualTo(201);
        }
        Client c = login(both);
        assertThat(body(c.get("/api/v1/me/companies")).size()).isEqualTo(2);

        JsonNode inB = body(c.in(companyB).get("/api/v1/branches"));
        assertThat(inB.get("totalElements").asLong()).isEqualTo(1);
        JsonNode inA = body(c.in(companyA).get("/api/v1/branches"));
        assertThat(inA.get("totalElements").asLong()).isZero();
        assertThat(body(c.in(companyA).get("/api/v1/companies/current")).get("name").asString()).isEqualTo("Company A");
        assertThat(body(c.in(companyB).get("/api/v1/companies/current")).get("name").asString()).isEqualTo("Company B");
    }

    @Test
    void removedMemberLosesAccessOnExistingSession() throws Exception {
        var user = createUser("removed", false);
        String employee = null;
        for (JsonNode r : body(ownerA.get("/api/v1/roles"))) {
            if (r.get("code").asString().equals("EMPLOYEE")) employee = r.get("id").asString();
        }
        MvcResult added = ownerA.post("/api/v1/members", Map.of("email", user.getEmail(), "roles", List.of(Map.of("roleId", employee))));
        Client c = login(user).in(companyA);
        assertThat(status(c.get("/api/v1/companies/current"))).isEqualTo(200);
        assertThat(status(ownerA.delete("/api/v1/members/" + body(added).get("id").asString()))).isEqualTo(204);
        assertThat(status(c.get("/api/v1/companies/current"))).isEqualTo(403);
    }

    @Test
    void malformedOrMissingCompanyHeaderIsHandled() throws Exception {
        Client noCompany = ownerA.in(null);
        MvcResult missing = noCompany.get("/api/v1/branches");
        assertThat(status(missing)).isEqualTo(400);
        assertThat(body(missing).get("code").asString()).isEqualTo("COMPANY_CONTEXT_REQUIRED");

        MvcResult unknown = ownerA.in(UUID.randomUUID()).get("/api/v1/branches");
        assertThat(status(unknown)).isEqualTo(403);
    }
}
