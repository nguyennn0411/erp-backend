package com.company.erp.modules.payroll;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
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

/** Flows 6 and 7 plus attendance and KPI: real HTTP, real database, real permission checks. */
class HrWorkflowIT extends CompanyTest {

    @Autowired
    JdbcTemplate jdbc;

    private UUID leaveType(String code) throws Exception {
        for (JsonNode t : body(owner.get("/api/v1/leave/types"))) {
            if (t.get("code").asString().equals(code)) return UUID.fromString(t.get("id").asString());
        }
        throw new IllegalStateException(code);
    }

    @Test
    void selfCheckInUsesCompanyTimeZoneAndScheduleAndManualEntriesNeedReason() throws Exception {
        UUID dept = createDepartment("ATT", null);
        Member staff = addMember("att", List.of(companyRole("EMPLOYEE")));
        UUID emp = createEmployee("E-ATT", dept, staff.userId());

        // Wednesday 2027-03-03 10:00 Asia/Ho_Chi_Minh (03:00Z): default schedule 08:30 + 10 min grace -> LATE
        clock.setNow(Instant.parse("2027-03-03T03:00:00Z"));
        MvcResult in = staff.client().post("/api/v1/me/attendance/check-in", null);
        assertThat(status(in)).as(in.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(body(in).get("status").asString()).isEqualTo("LATE");
        assertThat(body(in).get("workDate").asString()).isEqualTo("2027-03-03");
        assertThat(code(staff.client().post("/api/v1/me/attendance/check-in", null))).isEqualTo("ALREADY_CHECKED_IN");

        clock.setNow(Instant.parse("2027-03-03T11:00:00Z"));
        JsonNode out = body(staff.client().post("/api/v1/me/attendance/check-out", null));
        assertThat(out.get("workedMinutes").asInt()).isBetween(479, 481);

        JsonNode mine = body(staff.client().get("/api/v1/me/attendance?from=2027-03-01&to=2027-03-31"));
        assertThat(mine.get("records").size()).isEqualTo(1);
        assertThat(mine.get("today").get("status").asString()).isEqualTo("LATE");

        // employees cannot manage attendance; HR manual entry requires a reason and is audited
        assertThat(status(staff.client().get("/api/v1/attendance?from=2027-03-01&to=2027-03-31"))).isEqualTo(403);
        Member hr = addMember("hr-att", List.of(companyRole("HR_MANAGER")));
        MvcResult noReason = hr.client().post("/api/v1/attendance", Map.of("employeeId", emp, "workDate", "2027-03-02",
                "checkIn", "08:00", "checkOut", "17:00"));
        assertThat(status(noReason)).isEqualTo(400);
        MvcResult manual = hr.client().post("/api/v1/attendance", Map.of("employeeId", emp, "workDate", "2027-03-02",
                "checkIn", "08:00", "checkOut", "17:00", "note", "Quên chấm công"));
        assertThat(status(manual)).as(manual.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(body(manual).get("status").asString()).isEqualTo("PRESENT");
        assertThat(body(manual).get("source").asString()).isEqualTo("MANUAL");
        MvcResult future = hr.client().post("/api/v1/attendance", Map.of("employeeId", emp, "workDate", "2027-04-01",
                "checkIn", "08:00", "note", "x"));
        assertThat(code(future)).isEqualTo("FUTURE_DATE");

        JsonNode summary = body(hr.client().get("/api/v1/attendance/summary?from=2027-03-01&to=2027-03-05"));
        JsonNode row = summary.get(0);
        assertThat(row.get("present").asLong()).isEqualTo(1);
        assertThat(row.get("late").asLong()).isEqualTo(1);
        assertThat(row.get("workingDays").asInt()).isEqualTo(5);
        Integer audited = jdbc.queryForObject("select count(*) from audit_logs where company_id = ? and action = 'attendance.created'",
                Integer.class, companyId);
        assertThat(audited).isEqualTo(1);
    }

    @Test
    void leaveRequestIsApprovedByDepartmentManagerWithQuotaAndOverlapChecks() throws Exception {
        UUID dept = createDepartment("LV", null);
        UUID other = createDepartment("LV2", null);
        Member staff = addMember("lv-staff", List.of(companyRole("EMPLOYEE")));
        Member manager = addMember("lv-mgr", List.of(scopedRole("DEPARTMENT_MANAGER", "DEPARTMENT", dept)));
        Member otherManager = addMember("lv-mgr2", List.of(scopedRole("DEPARTMENT_MANAGER", "DEPARTMENT", other)));
        UUID emp = createEmployee("E-LV", dept, staff.userId());
        createEmployee("E-MGR", dept, manager.userId());
        UUID annual = leaveType("ANNUAL");

        // Monday-Tuesday = 2 working days
        MvcResult req = staff.client().post("/api/v1/leave/requests", Map.of("leaveTypeId", annual,
                "startDate", "2027-03-01", "endDate", "2027-03-02", "reason", "Việc gia đình"));
        assertThat(status(req)).as(req.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode r = body(req);
        assertThat(r.get("status").asString()).isEqualTo("PENDING");
        assertThat(new BigDecimal(r.get("days").asString())).isEqualByComparingTo("2");
        UUID requestId = UUID.fromString(r.get("id").asString());

        MvcResult overlap = staff.client().post("/api/v1/leave/requests", Map.of("leaveTypeId", annual,
                "startDate", "2027-03-02", "halfDay", true));
        assertThat(code(overlap)).isEqualTo("LEAVE_OVERLAP");
        // weekend only -> no working days
        assertThat(code(staff.client().post("/api/v1/leave/requests", Map.of("leaveTypeId", annual,
                "startDate", "2027-03-06", "endDate", "2027-03-07")))).isEqualTo("NO_WORKING_DAYS");

        assertThat(status(staff.client().post("/api/v1/leave/requests/" + requestId + "/approve", Map.of()))).isEqualTo(403);
        assertThat(status(otherManager.client().post("/api/v1/leave/requests/" + requestId + "/approve", Map.of()))).isEqualTo(403);
        assertThat(body(otherManager.client().get("/api/v1/leave/approvals")).get("totalElements").asLong()).isZero();

        JsonNode queue = body(manager.client().get("/api/v1/leave/approvals"));
        assertThat(queue.get("totalElements").asLong()).isEqualTo(1);
        assertThat(queue.get("items").get(0).get("canDecide").asBoolean()).isTrue();
        assertThat(status(manager.client().post("/api/v1/leave/requests/" + requestId + "/reject", Map.of()))).isEqualTo(400);
        MvcResult approved = manager.client().post("/api/v1/leave/requests/" + requestId + "/approve", Map.of("note", "OK"));
        assertThat(status(approved)).isEqualTo(200);
        assertThat(body(approved).get("status").asString()).isEqualTo("APPROVED");

        JsonNode balances = body(staff.client().get("/api/v1/me/leave/balances?year=2027"));
        JsonNode annualBalance = null;
        for (JsonNode b : balances) if (b.get("code").asString().equals("ANNUAL")) annualBalance = b;
        assertThat(new BigDecimal(annualBalance.get("remaining").asString())).isEqualByComparingTo("10");

        // 2 weeks = 10 working days fits exactly; one more day exceeds the quota
        assertThat(status(staff.client().post("/api/v1/leave/requests", Map.of("leaveTypeId", annual,
                "startDate", "2027-04-05", "endDate", "2027-04-16")))).isEqualTo(201);
        MvcResult exceeded = staff.client().post("/api/v1/leave/requests", Map.of("leaveTypeId", annual,
                "startDate", "2027-05-03", "halfDay", true));
        assertThat(code(exceeded)).isEqualTo("LEAVE_QUOTA_EXCEEDED");

        // a manager cannot approve their own request
        MvcResult own = manager.client().post("/api/v1/leave/requests", Map.of("leaveTypeId", leaveType("UNPAID"),
                "startDate", "2027-03-10", "endDate", "2027-03-10"));
        UUID ownId = id(own);
        MvcResult self = manager.client().post("/api/v1/leave/requests/" + ownId + "/approve", Map.of());
        assertThat(status(self)).isEqualTo(422);
        assertThat(code(self)).isEqualTo("SELF_APPROVAL_NOT_ALLOWED");

        // employee may cancel own pending request, but cannot revoke an approved one
        assertThat(status(staff.client().post("/api/v1/leave/requests/" + requestId + "/cancel", Map.of()))).isEqualTo(403);
        assertThat(emp).isNotNull();
    }

    @Test
    void payrollRunIsCalculatedSubmittedAndApprovedWithSeparationOfDuties() throws Exception {
        UUID dept = createDepartment("PAY", null);
        Member staff = addMember("pay-staff", List.of(companyRole("EMPLOYEE")));
        Member accountant = addMember("acc", List.of(companyRole("ACCOUNTANT")));
        Member finance = addMember("fin", List.of(companyRole("FINANCE_MANAGER")));
        Member hr = addMember("pay-hr", List.of(companyRole("HR_MANAGER")));
        UUID emp = createEmployee("E-PAY", dept, staff.userId());
        createEmployee("E-NOCOMP", dept, null);

        // HR permissions do not include payroll
        assertThat(status(hr.client().get("/api/v1/payroll/runs"))).isEqualTo(403);
        assertThat(status(hr.client().get("/api/v1/payroll/compensations"))).isEqualTo(403);
        assertThat(status(hr.client().put("/api/v1/payroll/compensations/" + emp, Map.of("baseSalary", 1)))).isEqualTo(403);

        MvcResult comp = accountant.client().put("/api/v1/payroll/compensations/" + emp,
                Map.of("baseSalary", "40000000", "dependents", 0));
        assertThat(status(comp)).as(comp.getResponse().getContentAsString()).isEqualTo(200);

        // one approved unpaid leave day in February 2027 (20 working days)
        MvcResult leave = owner.post("/api/v1/leave/requests", Map.of("employeeId", emp,
                "leaveTypeId", leaveType("UNPAID"), "startDate", "2027-02-10", "endDate", "2027-02-10"));
        assertThat(status(owner.post("/api/v1/leave/requests/" + id(leave) + "/approve", Map.of()))).isEqualTo(200);

        MvcResult created = accountant.client().post("/api/v1/payroll/runs", Map.of("name", "Lương tháng 2/2027",
                "periodStart", "2027-02-01", "periodEnd", "2027-02-28", "paidDaysSource", "FULL"));
        assertThat(status(created)).as(created.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode run = body(created);
        UUID runId = UUID.fromString(run.get("run").get("id").asString());
        assertThat(new BigDecimal(run.get("run").get("standardDays").asString())).isEqualByComparingTo("20");
        assertThat(run.get("lines").size()).isEqualTo(1);
        assertThat(run.get("missingCompensation").get(0).get("employeeCode").asString()).isEqualTo("E-NOCOMP");

        JsonNode line = run.get("lines").get(0);
        // 40M x 19/20 = 38M; insurance 10.5% of 40M = 4.2M; taxable 38M - 4.2M - 15.5M = 18.3M
        // tax 5M*5% + 5M*10% + 8M*15% + 0.3M*20% = 2.01M; net = 38M - 4.2M - 2.01M = 31.79M
        assertThat(new BigDecimal(line.get("paidDays").asString())).isEqualByComparingTo("19");
        assertThat(new BigDecimal(line.get("gross").asString())).isEqualByComparingTo("38000000");
        assertThat(new BigDecimal(line.get("insurance").asString())).isEqualByComparingTo("4200000");
        assertThat(new BigDecimal(line.get("incomeTax").asString())).isEqualByComparingTo("2010000");
        assertThat(new BigDecimal(line.get("net").asString())).isEqualByComparingTo("31790000");

        // manual bonus is recalculated, then submit
        Map<String, Object> adjust = new HashMap<>(Map.of("bonus", "1000000", "version", line.get("version").asLong()));
        MvcResult adjusted = accountant.client().put("/api/v1/payroll/runs/" + runId + "/lines/" + line.get("id").asString(), adjust);
        assertThat(status(adjusted)).as(adjusted.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode after = body(adjusted);
        assertThat(new BigDecimal(after.get("lines").get(0).get("gross").asString())).isEqualByComparingTo("39000000");

        long version = after.get("run").get("version").asLong();
        assertThat(body(staff.client().get("/api/v1/me/payslips")).size()).isZero();
        MvcResult submitted = accountant.client().post("/api/v1/payroll/runs/" + runId + "/submit", Map.of("version", version));
        assertThat(status(submitted)).isEqualTo(200);
        version = body(submitted).get("run").get("version").asLong();

        assertThat(status(accountant.client().post("/api/v1/payroll/runs/" + runId + "/approve", Map.of("version", version))))
                .isEqualTo(403);
        MvcResult approved = finance.client().post("/api/v1/payroll/runs/" + runId + "/approve", Map.of("version", version));
        assertThat(status(approved)).as(approved.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(body(approved).get("run").get("status").asString()).isEqualTo("APPROVED");

        MvcResult locked = accountant.client().put("/api/v1/payroll/runs/" + runId + "/lines/" + line.get("id").asString(),
                Map.of("bonus", "5", "version", after.get("lines").get(0).get("version").asLong()));
        assertThat(code(locked)).isEqualTo("PAYROLL_NOT_DRAFT");

        JsonNode payslips = body(staff.client().get("/api/v1/me/payslips"));
        assertThat(payslips.size()).isEqualTo(1);
        assertThat(new BigDecimal(payslips.get(0).get("line").get("net").asString())).isGreaterThan(new BigDecimal("31790000"));

        MvcResult csv = finance.client().get("/api/v1/payroll/runs/" + runId + "/export");
        assertThat(status(csv)).isEqualTo(200);
        assertThat(csv.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).contains("E-PAY");

        version = body(approved).get("run").get("version").asLong();
        assertThat(body(finance.client().post("/api/v1/payroll/runs/" + runId + "/mark-paid", Map.of("version", version)))
                .get("run").get("status").asString()).isEqualTo("PAID");

        // salary values never reach the audit log
        String details = jdbc.queryForObject("select string_agg(details::text || summary, ' ') from audit_logs where company_id = ?"
                + " and action like 'payroll.%'", String.class, companyId);
        assertThat(details).doesNotContain("40000000").doesNotContain("31790000").doesNotContain("38000000");
    }

    @Test
    void submitterCannotApproveOwnPayrollRunAndPeriodsAreUnique() throws Exception {
        UUID dept = createDepartment("SOD", null);
        UUID emp = createEmployee("E-SOD", dept, null);
        owner.put("/api/v1/payroll/compensations/" + emp, Map.of("baseSalary", "10000000"));
        MvcResult created = owner.post("/api/v1/payroll/runs", Map.of("name", "Tháng 3", "periodStart", "2027-03-01",
                "periodEnd", "2027-03-31"));
        UUID runId = UUID.fromString(body(created).get("run").get("id").asString());
        assertThat(code(owner.post("/api/v1/payroll/runs", Map.of("name", "Dup", "periodStart", "2027-03-01",
                "periodEnd", "2027-03-31")))).isEqualTo("PAYROLL_PERIOD_EXISTS");
        long version = body(created).get("run").get("version").asLong();
        MvcResult submitted = owner.post("/api/v1/payroll/runs/" + runId + "/submit", Map.of("version", version));
        version = body(submitted).get("run").get("version").asLong();
        MvcResult self = owner.post("/api/v1/payroll/runs/" + runId + "/approve", Map.of("version", version));
        assertThat(status(self)).isEqualTo(422);
        assertThat(code(self)).isEqualTo("SELF_APPROVAL_NOT_ALLOWED");
        MvcResult rejected = owner.post("/api/v1/payroll/runs/" + runId + "/reject", Map.of("note", "Sai số", "version", version));
        assertThat(body(rejected).get("run").get("status").asString()).isEqualTo("DRAFT");
        assertThat(body(rejected).get("run").get("rejectionNote").asString()).isEqualTo("Sai số");
    }

    @Test
    void kpiGoalsAreAssignedByManagersAndReportedByEmployees() throws Exception {
        UUID dept = createDepartment("KPI", null);
        Member staff = addMember("kpi-staff", List.of(companyRole("EMPLOYEE")));
        Member manager = addMember("kpi-mgr", List.of(scopedRole("DEPARTMENT_MANAGER", "DEPARTMENT", dept)));
        UUID emp = createEmployee("E-KPI", dept, staff.userId());

        assertThat(status(staff.client().post("/api/v1/kpi/goals", Map.of("employeeId", emp, "period", "2027-Q1",
                "title", "Self", "target", 10, "weight", 50)))).isEqualTo(403);
        MvcResult g1 = manager.client().post("/api/v1/kpi/goals", Map.of("employeeId", emp, "period", "2027-Q1",
                "title", "Doanh số", "unit", "triệu", "target", 100, "weight", 60));
        assertThat(status(g1)).as(g1.getResponse().getContentAsString()).isEqualTo(201);
        MvcResult g2 = manager.client().post("/api/v1/kpi/goals", Map.of("employeeId", emp, "period", "2027-Q1",
                "title", "Tỷ lệ lỗi", "target", 2, "weight", 40, "direction", "LOWER_IS_BETTER"));
        assertThat(code(manager.client().post("/api/v1/kpi/goals", Map.of("employeeId", emp, "period", "2027-13",
                "title", "Bad", "target", 1, "weight", 1)))).isEqualTo("INVALID_PERIOD");

        assertThat(status(staff.client().post("/api/v1/kpi/goals/" + id(g1) + "/check-ins", Map.of("value", 80, "note", "Tuần 6"))))
                .isEqualTo(200);
        assertThat(status(staff.client().post("/api/v1/kpi/goals/" + id(g2) + "/check-ins", Map.of("value", 4)))).isEqualTo(200);

        // 60% x 0.8 + 40% x (2/4 = 0.5) = 68.0
        JsonNode mine = body(staff.client().get("/api/v1/me/kpi?period=2027-Q1"));
        assertThat(new BigDecimal(mine.get("score").asString())).isEqualByComparingTo("68.0");
        JsonNode scores = body(manager.client().get("/api/v1/kpi/scores?period=2027-Q1"));
        assertThat(new BigDecimal(scores.get(0).get("score").asString())).isEqualByComparingTo("68.0");
        assertThat(body(staff.client().get("/api/v1/kpi/goals/" + id(g1) + "/check-ins")).size()).isEqualTo(1);
    }

    @Test
    void hrRecordsOfOtherCompaniesAreInvisible() throws Exception {
        UUID dept = createDepartment("ISO", null);
        UUID emp = createEmployee("E-ISO", dept, null);
        MvcResult leave = owner.post("/api/v1/leave/requests", Map.of("employeeId", emp, "leaveTypeId", leaveType("UNPAID"),
                "startDate", "2027-03-01", "endDate", "2027-03-01"));
        owner.put("/api/v1/payroll/compensations/" + emp, Map.of("baseSalary", "1000"));
        MvcResult run = owner.post("/api/v1/payroll/runs", Map.of("name", "Iso", "periodStart", "2027-01-01", "periodEnd", "2027-01-31"));
        UUID runId = UUID.fromString(body(run).get("run").get("id").asString());

        Client otherOwner = loginNew("other", true);
        UUID otherCompany = createCompany(otherOwner, "Công ty khác");
        Client other = otherOwner.in(otherCompany);
        assertThat(status(other.get("/api/v1/employees/" + emp))).isEqualTo(404);
        assertThat(status(other.get("/api/v1/departments/" + dept))).isEqualTo(404);
        assertThat(status(other.post("/api/v1/leave/requests/" + id(leave) + "/approve", Map.of()))).isEqualTo(404);
        assertThat(status(other.get("/api/v1/payroll/runs/" + runId))).isEqualTo(404);
        assertThat(status(other.put("/api/v1/payroll/compensations/" + emp, Map.of("baseSalary", "1")))).isEqualTo(404);
        assertThat(body(other.get("/api/v1/employees")).get("totalElements").asLong()).isZero();
        // referencing a foreign department in a payload is rejected
        MvcResult foreign = other.post("/api/v1/employees", Map.of("work", Map.of("code", "X", "fullName", "X",
                "hireDate", "2026-01-01", "departmentId", dept)));
        assertThat(code(foreign)).isEqualTo("INVALID_DEPARTMENT");
    }
}
