package com.company.erp.modules.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import com.company.erp.support.CompanyTest;

import tools.jackson.databind.JsonNode;

/**
 * The company's spreadsheet test cases (F01 tab 08, F26 tab 13, F27 tab 04) as behaviour: what the sheets flagged after the
 * fact (the "Sai" / "Thiếu" cases, ids in the comments) must now be refused. Real HTTP, database and permissions.
 */
class OperationsWorkflowIT extends CompanyTest {

    private static final String WF = "/api/v1/workflow";

    @Autowired
    JdbcTemplate jdbc;

    private Member director;
    private Member manager;
    private Member rnd;
    private Member content;
    private Member designer;
    private Member web;
    private Member ads;

    @BeforeEach
    void setUpTeam() throws Exception {
        clock.setNow(Instant.parse("2026-12-15T03:00:00Z"));
        director = member("director", "CEO", "GD", "SYS", true, true);
        manager = member("manager", "OPERATIONS_MANAGER", "QL", "SYS", true, true);
        rnd = member("rnd", "OPERATIONS_STAFF", "RND", "RND", false, false);
        content = member("content", "OPERATIONS_STAFF", "CT", "CNT", true, false);
        designer = member("designer", "OPERATIONS_STAFF", "DES", "IMV", false, false);
        web = member("web", "OPERATIONS_STAFF", "WEB", "WEB", false, false);
        ads = member("ads", "OPERATIONS_STAFF", "ADS", "ADS", true, false);
    }

    // ---------------------------------------------------------------- helpers

    private Member member(String name, String role, String position, String dept, boolean review, boolean approve) throws Exception {
        Member m = addMember(name, List.of(companyRole(role)));
        ok(owner.put(WF + "/team/" + m.userId(), Map.of("roleCode", position, "department", dept, "canReview", review, "canApprove", approve)));
        return m;
    }

    private JsonNode ok(MvcResult r) throws Exception {
        assertThat(status(r)).as(r.getResponse().getContentAsString()).isBetween(200, 201);
        return body(r);
    }

    private void refused(MvcResult r, String code) throws Exception {
        assertThat(code(r)).as(r.getResponse().getContentAsString()).isEqualTo(code);
    }

    private Map<String, Object> task(String dept, UUID product, Member assignee, Member reviewer) {
        Map<String, Object> m = new HashMap<>(Map.of("department", dept, "name", "Việc " + dept, "sopRef", "SOP-" + dept, "taskType", "OTHER",
                "priority", "P2", "assigneeId", assignee.userId(), "reviewerId", reviewer.userId(), "startDate", "2026-12-15",
                "deadline", "2026-12-18"));
        if (product != null) m.put("productId", product);
        return m;
    }

    private static Map<String, Object> with(Map<String, Object> base, Object... kv) {
        Map<String, Object> m = new HashMap<>(base);
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private String taskId(JsonNode detail) {
        return detail.get("task").get("id").asString();
    }

    private String st(String taskId) throws Exception {
        return ok(owner.get(WF + "/tasks/" + taskId)).get("task").get("status").asString();
    }

    private MvcResult act(Member m, String taskId, String action, Map<String, Object> body) throws Exception {
        return m.client().post(WF + "/tasks/" + taskId + "/" + action, body);
    }

    /** start → submit → QC pass by the reviewer → approve. */
    private void runToApproved(String id, Member assignee, Member reviewer, Member approver) throws Exception {
        ok(act(assignee, id, "start", null));
        ok(act(assignee, id, "submit", Map.of("outputLink", "https://drive.example/x", "outputVersion", "V01")));
        ok(act(reviewer, id, "qc", Map.of()));
        ok(act(approver, id, "decision", Map.of("decision", "APPROVED")));
    }

    private UUID product(String code, boolean withSku) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("code", code, "name", "Tất Giáng Sinh " + code));
        if (withSku) body.put("erpProductId", id(owner.post("/api/v1/products", Map.of("name", "ERP " + code, "variants", List.of(Map.of("sku", code + "-L"))))));
        return UUID.fromString(ok(manager.client().post(WF + "/products", body)).get("product").get("id").asString());
    }

    private void fillC2(UUID product) throws Exception {
        for (int i = 1; i <= 13; i++) {
            Member who = i == 9 || i == 13 ? manager : rnd;
            ok(who.client().put(WF + "/products/" + product + "/c2/" + i, Map.of("status", i == 4 ? "NA" : "OK")));
        }
    }

    private void completeC2(UUID product) throws Exception {
        fillC2(product);
        ok(rnd.client().post(WF + "/products/" + product + "/c2/submit", null));
        ok(manager.client().post(WF + "/products/" + product + "/c2/approve", null));
    }

    // ---------------------------------------------------------------- C2 gate (F01)

    @Test
    void c2NeedsAllItemsRealSkusNoOpenQuestionAndAnIndependentApproval() throws Exception {
        UUID p = product("STK-01", false);
        refused(manager.client().post(WF + "/products", Map.of("code", "stk-01", "name", "Trùng")), "PRODUCT_CODE_TAKEN");
        String c2 = WF + "/products/" + p + "/c2/";

        refused(rnd.client().put(c2 + 2, Map.of("status", "MISSING")), "MISSING_NO_NOTE"); // T01-27
        refused(rnd.client().put(c2 + 5, Map.of("status", "NA")), "NA_NOT_ALLOWED"); // T01-25
        refused(rnd.client().put(c2 + 3, Map.of("status", "OK")), "SKU_OK_BUT_NO_ROWS"); // T01-29
        refused(rnd.client().put(c2 + 9, Map.of("status", "OK")), "APPROVER_REQUIRED"); // selling price is management's
        refused(rnd.client().post(c2 + "submit", null), "C2_INCOMPLETE"); // T01-24

        UUID erp = id(owner.post("/api/v1/products", Map.of("name", "Stocking", "variants", List.of(Map.of("sku", "STK-01-L")))));
        long version = ok(owner.get(WF + "/products/" + p)).get("version").asLong();
        ok(manager.client().put(WF + "/products/" + p, Map.of("name", "Tất", "erpProductId", erp, "version", version)));
        fillC2(p);
        // an open question keeps the gate closed
        JsonNode asked = ok(content.client().post(WF + "/products/" + p + "/questions", Map.of("question", "Thời gian sản xuất?", "askedTo", "FF")));
        refused(rnd.client().post(c2 + "submit", null), "C2_INCOMPLETE");
        ok(rnd.client().post(WF + "/questions/" + asked.get("questions").get(0).get("id").asString() + "/answer", Map.of("answer", "3 ngày")));

        // T01-26: whoever submits cannot approve; staff without the right cannot either
        ok(manager.client().post(c2 + "submit", null));
        refused(manager.client().post(c2 + "approve", null), "SELF_APPROVAL_FORBIDDEN");
        refused(content.client().post(c2 + "approve", null), "APPROVER_REQUIRED");
        JsonNode done = ok(director.client().post(c2 + "approve", null));
        assertThat(done.get("product").get("c2Status").asString()).isEqualTo("HANDOFF_COMPLETE");
        assertThat(done.get("product").get("stage").asString()).isEqualTo("BUILD");
        refused(rnd.client().put(c2 + 2, Map.of("status", "OK")), "C2_LOCKED");
    }

    @Test
    void workWaitsForC2AndIsReleasedWhenItCompletesAndStoppedWhenItReopens() throws Exception {
        UUID p = product("STK-02", true);
        refused(manager.client().post(WF + "/tasks", task("CNT", null, content, manager)), "PRODUCT_REQUIRED");
        // T26-19 / T26-23: content may be planned but not started before C2; R&D work runs
        JsonNode cnt = ok(manager.client().post(WF + "/tasks", task("CNT", p, content, manager)));
        assertThat(cnt.get("task").get("status").asString()).isEqualTo("BLOCKED");
        assertThat(cnt.get("task").get("blockedKind").asString()).isEqualTo("C2");
        assertThat(cnt.get("task").get("number").asString()).isEqualTo("TSK-CNT-261215-01");
        refused(act(content, taskId(cnt), "start", null), "C2_NOT_COMPLETE");
        refused(act(content, taskId(cnt), "unblock", null), "C2_NOT_COMPLETE");
        JsonNode r = ok(manager.client().post(WF + "/tasks", task("RND", p, rnd, manager)));
        ok(act(rnd, taskId(r), "start", null));
        String design = taskId(ok(manager.client().post(WF + "/tasks", task("IMV", p, designer, manager))));

        completeC2(p);
        assertThat(st(taskId(cnt))).isEqualTo("TODO");
        ok(act(content, taskId(cnt), "start", null));
        ok(act(content, taskId(cnt), "submit", Map.of("outputLink", "https://x", "outputVersion", "V01")));

        refused(manager.client().post(WF + "/products/" + p + "/c2/reopen", Map.of("reason", " ")), "VALIDATION_FAILED");
        ok(manager.client().post(WF + "/products/" + p + "/c2/reopen", Map.of("reason", "Sai chất liệu")));
        assertThat(st(taskId(cnt))).isEqualTo("BLOCKED");
        assertThat(st(design)).isEqualTo("BLOCKED");
        assertThat(st(taskId(r))).isEqualTo("IN_PROGRESS");
        // after the gate closes again the withdrawn output has to be submitted again
        ok(rnd.client().post(WF + "/products/" + p + "/c2/submit", null));
        ok(director.client().post(WF + "/products/" + p + "/c2/approve", null));
        assertThat(st(taskId(cnt))).isEqualTo("IN_PROGRESS");
        assertThat(st(design)).isEqualTo("TODO");
    }

    // ---------------------------------------------------------------- tasks (F26)

    @Test
    void tasksRefuseWrongPeopleDatesAndDependencies() throws Exception {
        Map<String, Object> sys = task("SYS", null, rnd, manager);
        refused(rnd.client().post(WF + "/tasks", sys), "PERMISSION_DENIED");
        refused(manager.client().post(WF + "/tasks", with(sys, "reviewerId", rnd.userId())), "SELF_REVIEW"); // T26-05
        refused(manager.client().post(WF + "/tasks", with(sys, "approverId", rnd.userId())), "SELF_APPROVAL_FORBIDDEN"); // T26-06
        refused(manager.client().post(WF + "/tasks", with(sys, "approverId", content.userId())), "APPROVER_REQUIRED");
        refused(manager.client().post(WF + "/tasks", with(sys, "deadline", "2026-12-14")), "DEADLINE_BEFORE_START"); // T26-07
        refused(manager.client().post(WF + "/tasks", with(sys, "reviewerId", designer.userId())), "REVIEWER_NOT_ALLOWED"); // T26-09
        refused(manager.client().post(WF + "/tasks", with(sys, "reviewerId", ads.userId())), "REVIEWER_NOT_ALLOWED"); // RACI: Ads only WEB-12 / 13
        ok(manager.client().post(WF + "/tasks", with(sys, "reviewerId", ads.userId(), "sopRef", "WEB-12")));
        refused(manager.client().post(WF + "/tasks", with(sys, "reviewerId", content.userId(), "sopRef", "MKT-IV07")), "REVIEWER_NOT_ALLOWED");
        ok(manager.client().post(WF + "/tasks", with(sys, "reviewerId", content.userId(), "sopRef", "MKT-IV03")));
        Member outsider = addMember("outsider", List.of(companyRole("EMPLOYEE")));
        refused(manager.client().post(WF + "/tasks", with(sys, "assigneeId", outsider.userId())), "ASSIGNEE_NOT_IN_TEAM"); // T26-14
        refused(manager.client().post(WF + "/tasks", with(sys, "dependsOnId", UUID.randomUUID())), "DEP_NOT_FOUND"); // T26-17

        // T26-08: no start before the dependency is approved; a task blocked by it is released by the approval
        String first = taskId(ok(manager.client().post(WF + "/tasks", sys)));
        String second = taskId(ok(manager.client().post(WF + "/tasks", with(task("SYS", null, designer, manager), "dependsOnId", first))));
        refused(act(designer, second, "start", null), "DEP_NOT_READY");
        refused(act(designer, second, "block", Map.of("kind", "TASK")), "BLOCKED_NO_REASON"); // T26-16
        ok(act(designer, second, "block", Map.of("kind", "TASK", "reason", "Chờ việc trước")));
        refused(act(designer, second, "unblock", null), "DEP_NOT_READY");
        JsonNode f = ok(owner.get(WF + "/tasks/" + first)).get("task");
        refused(manager.client().put(WF + "/tasks/" + first, with(sys, "dependsOnId", second, "version", f.get("version").asLong())), "DEPENDENCY_CYCLE");
        refused(act(manager, first, "cancel", Map.of("reason", "Thôi")), "HAS_DEPENDENTS");
        runToApproved(first, rnd, manager, director);
        assertThat(st(second)).isEqualTo("TODO");

        // waiting for somebody outside the team needs a reason, not a task
        String third = taskId(ok(manager.client().post(WF + "/tasks", sys)));
        refused(act(designer, third, "block", Map.of("kind", "EXTERNAL", "reason", "x")), "PERMISSION_DENIED"); // neither assignee nor manager
        ok(act(rnd, third, "start", null));
        ok(act(rnd, third, "block", Map.of("kind", "EXTERNAL", "reason", "Chờ nhà cung cấp báo giá")));
        ok(act(rnd, third, "unblock", null));
        assertThat(st(third)).isEqualTo("IN_PROGRESS");
        ok(act(manager, third, "cancel", Map.of("reason", "Không cần nữa")));
    }

    @Test
    void workOfTheOnlyApproverIsRefusedUpFront() throws Exception {
        ok(owner.put(WF + "/team/" + director.userId(), Map.of("roleCode", "GD", "department", "SYS", "canReview", true, "canApprove", false)));
        assertThat(ok(owner.get(WF + "/team")).get("singleApprover").asBoolean()).isTrue();
        refused(owner.post(WF + "/tasks", task("SYS", null, manager, director)), "NO_INDEPENDENT_APPROVER");
    }

    // ---------------------------------------------------------------- QC & approval (F27)

    @Test
    void qcAndApprovalAreIndependentAndFollowTheErrorCounts() throws Exception {
        String t = taskId(ok(manager.client().post(WF + "/tasks", with(task("SYS", null, rnd, manager), "approverId", director.userId()))));
        refused(act(designer, t, "start", null), "NOT_ASSIGNEE");
        ok(act(rnd, t, "start", null));
        refused(act(rnd, t, "submit", Map.of("outputVersion", "V01")), "NO_OUTPUT_LINK"); // T26-11
        refused(act(rnd, t, "submit", Map.of("outputLink", "https://x", "outputVersion", "01")), "BAD_VERSION"); // T27-10
        refused(act(rnd, t, "submit", Map.of("outputLink", "https://x", "outputVersion", "V01", "major", 1)), "SELF_QC_FAILED");
        ok(act(rnd, t, "submit", Map.of("outputLink", "https://x", "outputVersion", "V01", "minor", 1)));

        refused(act(rnd, t, "qc", Map.of()), "SELF_REVIEW");
        refused(act(content, t, "qc", Map.of()), "REVIEWER_NOT_ALLOWED");
        refused(act(director, t, "decision", Map.of("decision", "APPROVED")), "NO_QC_PASS"); // T26-12
        assertThat(ok(manager.client().get(WF + "/queue")).get("toReview").size()).isEqualTo(1);
        assertThat(ok(director.client().get(WF + "/queue")).get("toReview").size()).isZero();

        refused(act(manager, t, "qc", Map.of("major", 1)), "FAIL_NEEDS_COMMENT"); // T27-08: a failure must say what is wrong
        JsonNode failed = ok(act(manager, t, "qc", Map.of("major", 1, "comments", "Sai màu cổ tất")));
        assertThat(failed.get("task").get("status").asString()).isEqualTo("REVISION");
        assertThat(failed.get("task").get("revisionCount").asInt()).isEqualTo(1);
        ok(act(rnd, t, "submit", Map.of("outputLink", "https://x", "outputVersion", "V02")));
        JsonNode passed = ok(act(manager, t, "qc", Map.of("minor", 2)));
        JsonNode log = passed.get("logs").get(3);
        assertThat(log.get("attempt").asInt()).isEqualTo(2); // T27-03
        assertThat(log.get("result").asString()).isEqualTo("PASS_WITH_MINOR"); // derived, T27-05 / T27-13
        assertThat(log.get("versionRef").asString()).isEqualTo("V02");
        assertThat(log.get("number").asString()).startsWith("QCL-261215-");

        refused(act(manager, t, "decision", Map.of("decision", "APPROVED")), "APPROVER_REQUIRED"); // the director was assigned
        refused(act(director, t, "decision", Map.of()), "NO_DECISION");
        refused(act(director, t, "decision", Map.of("decision", "APPROVED", "major", 1, "comments", "x")), "APPROVED_WITH_CRITICAL_MAJOR"); // T27-07
        refused(act(director, t, "decision", Map.of("decision", "REVISION_REQUIRED")), "NOTE_REQUIRED");
        ok(act(director, t, "decision", Map.of("decision", "APPROVED")));

        // DONE needs somebody else to accept the output; on time is judged by the deadline
        refused(act(rnd, t, "receive", Map.of("decision", "APPROVED")), "SELF_REVIEW");
        JsonNode done = ok(act(web, t, "receive", Map.of("decision", "APPROVED")));
        assertThat(done.get("task").get("status").asString()).isEqualTo("DONE");
        assertThat(done.get("task").get("completedOn").asString()).isEqualTo("2026-12-15");
        assertThat(done.get("task").get("onTime").asBoolean()).isTrue();
        assertThat(done.get("logs").size()).isEqualTo(6);
        assertThatThrownBy(() -> jdbc.update("update wf_qc_logs set comments = 'x' where company_id = ?", companyId))
                .hasMessageContaining("append-only");
        Integer audited = jdbc.queryForObject("select count(distinct action) from audit_logs where company_id = ? and action like 'workflow_task.%'",
                Integer.class, companyId);
        assertThat(audited).isGreaterThanOrEqualTo(6);
    }

    @Test
    void publishingAndLaunchingAdsNeedTheGoLiveConfirmation() throws Exception {
        UUID p = product("STK-03", true);
        String goLive = WF + "/products/" + p + "/go-live";
        refused(manager.client().put(goLive, Map.of("web", true, "evidence", "F27 C3-01")), "C2_NOT_COMPLETE");
        completeC2(p);
        String publish = taskId(ok(manager.client().post(WF + "/tasks", with(task("WEB", p, web, manager), "taskType", "WEB_PUBLISH"))));
        String launch = taskId(ok(manager.client().post(WF + "/tasks", with(task("ADS", p, ads, manager), "taskType", "ADS_LAUNCH"))));
        ok(act(web, publish, "start", null));
        ok(act(web, publish, "submit", Map.of("outputLink", "https://x", "outputVersion", "V01")));
        ok(act(manager, publish, "qc", Map.of()));
        refused(act(director, publish, "decision", Map.of("decision", "APPROVED")), "PUBLISH_NOT_ELIGIBLE");
        refused(act(ads, launch, "start", null), "ADS_NOT_ELIGIBLE"); // T26-22

        refused(web.client().put(goLive, Map.of("web", true, "evidence", "x")), "APPROVER_REQUIRED");
        refused(manager.client().put(goLive, Map.of("web", true)), "EVIDENCE_REQUIRED");
        refused(manager.client().put(goLive, Map.of("ads", true, "evidence", "x")), "ADS_BEFORE_WEB");
        ok(manager.client().put(goLive, Map.of("web", true, "evidence", "F27 C3-01")));
        ok(act(director, publish, "decision", Map.of("decision", "APPROVED")));
        refused(act(ads, launch, "start", null), "ADS_NOT_ELIGIBLE");
        ok(manager.client().put(goLive, Map.of("web", true, "ads", true, "evidence", "F27 C3-01")));
        ok(act(ads, launch, "start", null));
        assertThat(ok(owner.get(WF + "/products")).get(0).get("stage").asString()).isEqualTo("ADS_READY");
    }

    @Test
    void overdueWorkIsFlaggedAndOtherCompaniesSeeNothing() throws Exception {
        String t = taskId(ok(manager.client().post(WF + "/tasks", task("SYS", null, rnd, manager))));
        clock.setNow(Instant.parse("2026-12-17T03:00:00Z"));
        assertThat(ok(owner.get(WF + "/tasks")).get(0).get("deadlineFlag").asString()).isEqualTo("DUE_SOON");
        clock.setNow(Instant.parse("2026-12-18T17:30:00Z")); // already the 19th in Vietnam
        JsonNode late = ok(owner.get(WF + "/tasks?overdue=true&personId=" + rnd.userId()));
        assertThat(late.size()).isEqualTo(1);
        assertThat(late.get(0).get("deadlineFlag").asString()).isEqualTo("OVERDUE");
        assertThat(ok(owner.get(WF + "/tasks?status=DONE")).size()).isZero();

        Client stranger = loginNew("wf-stranger", true);
        Client other = stranger.in(createCompany(stranger, "Công ty khác"));
        assertThat(status(other.get(WF + "/tasks/" + t))).isEqualTo(404);
        assertThat(ok(other.get(WF + "/tasks")).size()).isZero();
        Member employee = addMember("wf-employee", List.of(companyRole("EMPLOYEE")));
        assertThat(status(employee.client().get(WF + "/tasks"))).isEqualTo(403);
    }
}
