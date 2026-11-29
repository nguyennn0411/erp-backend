package com.company.erp.modules.employees;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import com.company.erp.support.CompanyTest;

import tools.jackson.databind.JsonNode;

/** Flows 2 and 3: departments / org chart, employees with department-scoped access and private data protection. */
class OrganizationEmployeesIT extends CompanyTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void departmentTreeWithCycleAndDeleteProtection() throws Exception {
        UUID sales = createDepartment("SALES", null);
        UUID north = createDepartment("SALES-N", sales);

        MvcResult dup = owner.post("/api/v1/departments", Map.of("code", "sales", "name", "Dup"));
        assertThat(status(dup)).isEqualTo(409);
        assertThat(code(dup)).isEqualTo("DEPARTMENT_CODE_TAKEN");

        long version = body(owner.get("/api/v1/departments/" + sales)).get("version").asLong();
        MvcResult cycle = owner.put("/api/v1/departments/" + sales,
                Map.of("code", "SALES", "name", "Sales", "parentId", north, "version", version));
        assertThat(status(cycle)).isEqualTo(422);
        assertThat(code(cycle)).isEqualTo("DEPARTMENT_CYCLE");

        MvcResult hasChildren = owner.delete("/api/v1/departments/" + sales);
        assertThat(status(hasChildren)).isEqualTo(409);
        assertThat(code(hasChildren)).isEqualTo("DEPARTMENT_HAS_CHILDREN");

        createEmployee("E-ORG", north, null);
        JsonNode chart = body(owner.get("/api/v1/org-chart"));
        assertThat(chart.get("departments").size()).isEqualTo(2);
        assertThat(chart.get("totalHeadcount").asLong()).isEqualTo(1);
        JsonNode northNode = null;
        for (JsonNode n : chart.get("departments")) if (n.get("id").asString().equals(north.toString())) northNode = n;
        assertThat(northNode.get("parentId").asString()).isEqualTo(sales.toString());
        assertThat(northNode.get("headcount").asLong()).isEqualTo(1);

        MvcResult inUse = owner.delete("/api/v1/departments/" + north);
        assertThat(status(inUse)).isEqualTo(409);
        assertThat(code(inUse)).isEqualTo("DEPARTMENT_IN_USE");

        MvcResult position = owner.post("/api/v1/positions", Map.of("code", "DEV", "name", "Lập trình viên", "level", 3));
        assertThat(status(position)).isEqualTo(201);
        assertThat(body(owner.get("/api/v1/positions?q=lập")).get("totalElements").asLong()).isEqualTo(1);
    }

    @Test
    void departmentManagerOnlySeesOwnDepartmentAndPrivateDataIsProtected() throws Exception {
        UUID a = createDepartment("A", null);
        UUID aSub = createDepartment("A-1", a);
        UUID b = createDepartment("B", null);
        UUID inA = createEmployee("EA", aSub, null);
        UUID inB = createEmployee("EB", b, null);

        Member manager = addMember("mgr", List.of(scopedRole("DEPARTMENT_MANAGER", "DEPARTMENT", a)));
        JsonNode visible = body(manager.client().get("/api/v1/employees"));
        assertThat(visible.get("totalElements").asLong()).isEqualTo(1);
        assertThat(visible.get("items").get(0).get("id").asString()).isEqualTo(inA.toString());
        assertThat(status(manager.client().get("/api/v1/employees/" + inB))).isEqualTo(403);

        JsonNode detailForManager = body(manager.client().get("/api/v1/employees/" + inA));
        assertThat(detailForManager.get("privateAccess").asString()).isEqualTo("NONE");
        assertThat(detailForManager.get("privateInfo").isNull()).isTrue();
        assertThat(status(manager.client().post("/api/v1/employees", Map.of("work",
                Map.of("code", "X1", "fullName", "X", "hireDate", "2026-01-01", "departmentId", b))))).isEqualTo(403);

        // HR sets private data; it is encrypted at rest and readable only with employee_private:read
        Member hr = addMember("hr", List.of(companyRole("HR_MANAGER")));
        long version = body(hr.client().get("/api/v1/employees/" + inA)).get("employee").get("version").asLong();
        Map<String, Object> priv = new HashMap<>(Map.of("nationalId", "079123456789", "bankAccount", "0123456789",
                "bankName", "VCB", "address", "Quận 1, TP.HCM"));
        MvcResult upd = hr.client().put("/api/v1/employees/" + inA + "/private", Map.of("privateInfo", priv, "version", version));
        assertThat(status(upd)).as(upd.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(body(upd).get("privateInfo").get("nationalId").asString()).isEqualTo("079123456789");

        String stored = jdbc.queryForObject("select national_id_enc from employees where id = ?", String.class, inA);
        assertThat(stored).startsWith("v1:").doesNotContain("079123456789");
        String auditDetails = jdbc.queryForObject(
                "select string_agg(details::text, ' ') from audit_logs where company_id = ? and action like 'employee.%'",
                String.class, companyId);
        assertThat(auditDetails).doesNotContain("079123456789").doesNotContain("0123456789");

        // manager still cannot see it; plain employee cannot list employees at all
        assertThat(body(manager.client().get("/api/v1/employees/" + inA)).get("privateInfo").isNull()).isTrue();
        Member plain = addMember("plain", List.of(companyRole("EMPLOYEE")));
        assertThat(status(plain.client().get("/api/v1/employees"))).isEqualTo(403);
        assertThat(status(manager.client().get("/api/v1/employees/export"))).isEqualTo(403);
        MvcResult csv = hr.client().get("/api/v1/employees/export");
        assertThat(status(csv)).isEqualTo(200);
        assertThat(csv.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                .contains("EA").doesNotContain("079123456789");
    }

    @Test
    void employeeLinkedToAccountUsesSelfService() throws Exception {
        UUID dept = createDepartment("OPS", null);
        Member staff = addMember("staff", List.of(companyRole("EMPLOYEE")));
        UUID emp = createEmployee("E-SELF", dept, staff.userId());

        MvcResult duplicateLink = owner.post("/api/v1/employees", Map.of("work",
                Map.of("code", "E-DUP", "fullName", "Dup", "hireDate", "2026-01-01", "userId", staff.userId())));
        assertThat(status(duplicateLink)).isEqualTo(409);
        assertThat(code(duplicateLink)).isEqualTo("USER_ALREADY_LINKED");

        JsonNode me = body(staff.client().get("/api/v1/me/employee"));
        assertThat(me.get("self").asBoolean()).isTrue();
        assertThat(me.get("employee").get("id").asString()).isEqualTo(emp.toString());
        assertThat(me.get("privateAccess").asString()).isEqualTo("READ");
        assertThat(status(staff.client().get("/api/v1/employees/" + emp))).isEqualTo(200);

        long version = me.get("employee").get("version").asLong();
        MvcResult contact = staff.client().put("/api/v1/me/employee/contact",
                Map.of("personalPhone", "0909000111", "address", "Hà Nội", "version", version));
        assertThat(status(contact)).isEqualTo(200);
        assertThat(body(contact).get("privateInfo").get("address").asString()).isEqualTo("Hà Nội");

        // self-service does not grant HR edit rights on the own record
        assertThat(status(staff.client().put("/api/v1/employees/" + emp, Map.of("code", "E-SELF", "fullName", "Hacked",
                "hireDate", "2026-01-01", "version", version + 1)))).isEqualTo(403);
    }

    @Test
    void terminationRulesAndManagerCycle() throws Exception {
        UUID boss = createEmployee("BOSS", null, null);
        Map<String, Object> work = new HashMap<>(Map.of("code", "W1", "fullName", "Worker", "hireDate", "2026-01-01",
                "managerId", boss));
        MvcResult w = owner.post("/api/v1/employees", Map.of("work", work));
        assertThat(status(w)).isEqualTo(201);
        UUID worker = UUID.fromString(body(w).get("employee").get("id").asString());

        long bossVersion = body(owner.get("/api/v1/employees/" + boss)).get("employee").get("version").asLong();
        MvcResult cycle = owner.put("/api/v1/employees/" + boss, Map.of("code", "BOSS", "fullName", "Boss",
                "hireDate", "2026-01-01", "managerId", worker, "version", bossVersion));
        assertThat(status(cycle)).isEqualTo(422);
        assertThat(code(cycle)).isEqualTo("MANAGER_CYCLE");

        long v = body(owner.get("/api/v1/employees/" + worker)).get("employee").get("version").asLong();
        MvcResult noDate = owner.put("/api/v1/employees/" + worker, Map.of("code", "W1", "fullName", "Worker",
                "hireDate", "2026-01-01", "status", "TERMINATED", "version", v));
        assertThat(status(noDate)).isEqualTo(400);
        assertThat(code(noDate)).isEqualTo("TERMINATION_DATE_REQUIRED");
    }

    @Test
    void departmentScopedRoleAssignmentsAreValidated() throws Exception {
        UUID dept = createDepartment("SCOPE", null);
        Member m = addMember("scoped", List.of(scopedRole("DEPARTMENT_MANAGER", "DEPARTMENT", dept)));
        JsonNode access = body(m.client().get("/api/v1/me/access"));
        assertThat(access.get("scopedGrants").toString()).contains(dept.toString());

        MvcResult bad = owner.post("/api/v1/members", Map.of("email", unique("bad") + "@erp.test", "fullName", "Bad",
                "initialPassword", "Initial-passw0rd-1", "roles", List.of(scopedRole("DEPARTMENT_MANAGER", "DEPARTMENT", UUID.randomUUID()))));
        assertThat(status(bad)).isEqualTo(400);
        assertThat(code(bad)).isEqualTo("INVALID_SCOPE");

        // deleting the department removes the dangling scoped assignment
        assertThat(status(owner.delete("/api/v1/departments/" + dept))).isEqualTo(204);
        Integer left = jdbc.queryForObject("select count(*) from role_assignments where scope_id = ?", Integer.class, dept);
        assertThat(left).isZero();
    }
}
