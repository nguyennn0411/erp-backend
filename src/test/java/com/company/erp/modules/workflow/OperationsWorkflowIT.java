package com.company.erp.modules.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.databind.JsonNode;

/**
 * The company's spreadsheet test cases (F01 tab 08, F26 tab 13, F27 tab 04) as behaviour: what the sheets flagged after the
 * fact (the "Sai" / "Thiếu" cases, ids in the comments) must now be refused. Real HTTP, database and permissions.
 */
class OperationsWorkflowIT extends WorkflowTest {

    @Autowired
    JdbcTemplate jdbc;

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

        Map<String, Object> major = Map.of("errorCode", "WRONG_COLOR", "severity", "MAJOR", "description", "Sai màu cổ tất");
        refused(act(manager, t, "qc", Map.of("issues", List.of(with(major, "description", " ")))), "VALIDATION_FAILED"); // T27-08: say what is wrong
        JsonNode failed = ok(act(manager, t, "qc", Map.of("issues", List.of(major))));
        assertThat(failed.get("logs").get(1).get("comments").asString()).isEqualTo("Sai màu cổ tất");
        assertThat(failed.get("task").get("status").asString()).isEqualTo("REVISION");
        assertThat(failed.get("task").get("revisionCount").asInt()).isEqualTo(1);
        String issue = WF + "/issues/" + ok(rnd.client().get(WF + "/issues?mine=true")).get(0).get("id").asString();
        ok(rnd.client().post(issue + "/repaired", Map.of("rootCause", "Chọn nhầm mã màu", "repairAction", "Đổi về mã đã duyệt")));
        ok(act(rnd, t, "submit", Map.of("outputLink", "https://x", "outputVersion", "V02")));
        ok(manager.client().post(issue + "/recheck", Map.of("passed", true)));
        JsonNode passed = ok(act(manager, t, "qc", Map.of("minor", 2)));
        JsonNode log = passed.get("logs").get(3);
        assertThat(log.get("attempt").asInt()).isEqualTo(2); // T27-03
        assertThat(log.get("result").asString()).isEqualTo("PASS_WITH_MINOR"); // derived, T27-05 / T27-13
        assertThat(log.get("versionRef").asString()).isEqualTo("V02");
        assertThat(log.get("number").asString()).startsWith("QCL-261215-");

        refused(act(manager, t, "decision", Map.of("decision", "APPROVED")), "APPROVER_REQUIRED"); // the director was assigned
        refused(act(director, t, "decision", Map.of()), "NO_DECISION");
        refused(act(director, t, "decision", Map.of("decision", "APPROVED", "issues", List.of(major))), "APPROVED_WITH_CRITICAL_MAJOR"); // T27-07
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
        completeC2(p);
        String publish = taskId(ok(manager.client().post(WF + "/tasks", with(task("WEB", p, web, manager), "taskType", "WEB_PUBLISH"))));
        String launch = taskId(ok(manager.client().post(WF + "/tasks", with(task("ADS", p, ads, manager), "taskType", "ADS_LAUNCH"))));
        ok(act(web, publish, "start", null));
        ok(act(web, publish, "submit", Map.of("outputLink", "https://x", "outputVersion", "V01")));
        ok(act(manager, publish, "qc", Map.of()));
        refused(act(director, publish, "decision", Map.of("decision", "APPROVED")), "PUBLISH_NOT_ELIGIBLE");
        refused(act(ads, launch, "start", null), "ADS_NOT_ELIGIBLE"); // T26-22

        String path = WF + "/products/" + p;
        Map<String, Object> pass = Map.of("status", "PASS", "evidenceForm", "F27", "evidence", "C3-01");
        for (String i : List.of("M1", "M2", "M3", "I1", "I2", "I3", "I4", "W1", "W2", "W3", "W4")) ok(manager.client().put(path + "/c3/" + i, pass));
        ok(manager.client().post(path + "/c3/submit", null));
        ok(director.client().post(path + "/c3/approve-web", null));
        refused(act(director, publish, "decision", Map.of("decision", "APPROVED")), "PUBLISH_NOT_ELIGIBLE"); // approved, but no launch decision yet
        ok(director.client().post(path + "/launch", Map.of("decision", "GO_ORGANIC", "reason", "Bán trước")));
        ok(act(director, publish, "decision", Map.of("decision", "APPROVED")));
        refused(act(ads, launch, "start", null), "ADS_NOT_ELIGIBLE");
        for (String i : List.of("W5", "W6", "A1", "A2", "A3", "A4", "X1", "X2")) ok(manager.client().put(path + "/c3/" + i, pass));
        ok(director.client().post(path + "/c3/approve-ads", null));
        ok(director.client().post(path + "/launch", Map.of("decision", "GO", "reason", "Đủ 19 mục")));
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
