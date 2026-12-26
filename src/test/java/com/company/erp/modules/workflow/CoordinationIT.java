package com.company.erp.modules.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * Work between departments: hand-offs (SYS-05), issues (F28 tab 04, T28-…), the C3 Go-Live gate (F27 tab 04, T27-14…29) and the
 * coordination page. What the sheets flagged must be refused.
 */
class CoordinationIT extends WorkflowTest {

    private static final List<Integer> ALL_CHECKS = List.of(1, 2, 3, 4, 5, 6, 7);

    private Map<String, Object> handoff(String code, String to, Member receiver) {
        return new HashMap<>(Map.of("code", code, "toDepartment", to, "receiverId", receiver.userId(), "quantity", "8 ảnh = 4 SEO × 2 SKU",
                "limitations", "Không có", "packageComplete", true));
    }

    private String send(Member sender, String task, Map<String, Object> body) throws Exception {
        return ok(sender.client().post(WF + "/tasks/" + task + "/handoffs", body)).get("id").asString();
    }

    private Map<String, Object> issue(String code, String severity) {
        return Map.of("errorCode", code, "severity", severity, "description", "Thiếu SEO04 của SKU RED");
    }

    private JsonNode find(JsonNode list, String field, String value) {
        return StreamSupport.stream(list.spliterator(), false).filter(n -> value.equals(n.get(field).asString())).findFirst().orElseThrow();
    }

    private JsonNode wait(JsonNode overview, String kind) {
        return find(overview.get("waits"), "kind", kind);
    }

    // ---------------------------------------------------------------- hand-offs

    @Test
    void anApprovedOutputGoesToEachDepartmentAndEachConfirmsForItself() throws Exception {
        UUID p = product("STK-11", true);
        completeC2(p);
        String images = taskId(ok(manager.client().post(WF + "/tasks", task("IMV", p, designer, manager))));
        String path = WF + "/tasks/" + images + "/handoffs";
        refused(designer.client().post(path, handoff("H06", "WEB", web)), "OUTPUT_NOT_APPROVED");
        runToApproved(images, designer, manager, director);
        assertThat(wait(ok(manager.client().get(WF + "/overview")), "NOT_SENT").get("on").asString()).isEqualTo("IMV");

        refused(designer.client().post(path, handoff("H08", "WEB", web)), "HANDOFF_ROUTE"); // H08 is content → web
        refused(designer.client().post(path, handoff("H06", "ADS", ads)), "HANDOFF_ROUTE");
        refused(designer.client().post(path, handoff("H06", "WEB", ads)), "RECEIVER_NOT_IN_DEPARTMENT");
        refused(designer.client().post(path, with(handoff("H06", "WEB", web), "packageComplete", false)), "HANDOFF_INCOMPLETE");
        refused(designer.client().post(path, with(handoff("H06", "WEB", web), "limitations", " ")), "VALIDATION_FAILED");
        refused(content.client().post(path, handoff("H06", "WEB", web)), "PERMISSION_DENIED");
        String toWeb = send(designer, images, handoff("H06", "WEB", web));
        String toAds = send(designer, images, handoff("H07", "ADS", ads));
        refused(designer.client().post(path, handoff("H06", "WEB", web)), "ALREADY_HANDED_OVER");
        refused(act(web, images, "receive", Map.of("decision", "APPROVED")), "USE_HANDOFF");
        JsonNode mine = ok(web.client().get(WF + "/handoffs?mine=true"));
        assertThat(mine.size()).isEqualTo(1);
        assertThat(mine.get(0).get("dueDate").asString()).isEqualTo("2026-12-16");
        assertThat(mine.get(0).get("link").asString()).isEqualTo("https://drive.example/x"); // the approved output by default
        assertThat(mine.get(0).get("actions").toString()).contains("ACCEPT", "RETURN");

        String receipt = WF + "/handoffs/" + toWeb + "/receipt";
        refused(ads.client().post(receipt, Map.of("accept", true, "passedChecks", ALL_CHECKS)), "NOT_RECEIVER");
        refused(web.client().post(receipt, Map.of("accept", true, "passedChecks", List.of(1, 2, 3))), "CHECKS_INCOMPLETE");
        refused(web.client().post(receipt, Map.of("accept", true, "passedChecks", ALL_CHECKS, "issues", List.of(issue("MISSING_INPUT", "MAJOR")))),
                "APPROVED_WITH_CRITICAL_MAJOR");
        refused(web.client().post(receipt, Map.of("accept", false, "comments", "Thiếu ảnh")), "RETURN_NEEDS_ISSUE");
        ok(web.client().post(receipt, Map.of("accept", true, "passedChecks", ALL_CHECKS)));
        assertThat(st(images)).isEqualTo("APPROVED"); // Ads has not confirmed yet

        // Ads returns it: the error becomes the sender's issue, and Web has to get the repaired version too
        JsonNode returned = ok(ads.client().post(WF + "/handoffs/" + toAds + "/receipt",
                Map.of("accept", false, "passedChecks", List.of(1, 2), "issues", List.of(issue("MISSING_INPUT", "MAJOR")))));
        assertThat(returned.get("status").asString()).isEqualTo("RETURNED");
        assertThat(st(images)).isEqualTo("REVISION");
        JsonNode issue = ok(designer.client().get(WF + "/issues?mine=true")).get(0);
        assertThat(issue.get("detectedAt").asString()).isEqualTo("HANDOFF");
        assertThat(issue.get("number").asString()).isEqualTo("ISS-261215-01");
        assertThat(issue.get("ownerId").asString()).isEqualTo(designer.userId().toString());

        Map<String, Object> v2 = Map.of("outputLink", "https://drive.example/x", "outputVersion", "V02");
        refused(act(designer, images, "submit", v2), "ISSUES_NOT_REPAIRED");
        String iss = WF + "/issues/" + issue.get("id").asString();
        ok(designer.client().post(iss + "/repaired", Map.of("rootCause", "Đếm sót SKU", "repairAction", "Xuất thêm SEO04")));
        ok(act(designer, images, "submit", v2));
        refused(act(manager, images, "qc", Map.of()), "RECHECK_FIRST");
        ok(manager.client().post(iss + "/recheck", Map.of("passed", true)));
        ok(act(manager, images, "qc", Map.of()));
        ok(act(director, images, "decision", Map.of("decision", "APPROVED")));

        JsonNode all = ok(designer.client().get(WF + "/handoffs?taskId=" + images));
        assertThat(find(all, "code", "H06").get("status").asString()).isEqualTo("SUPERSEDED");
        assertThat(find(all, "code", "H06").get("actions").toString()).contains("RESEND");
        String again = send(designer, images, handoff("H06", "WEB", web));
        ok(web.client().post(WF + "/handoffs/" + again + "/receipt", Map.of("accept", true, "passedChecks", ALL_CHECKS)));
        assertThat(st(images)).isEqualTo("APPROVED");
        // Ads no longer needs it: without a receiver left to confirm, the task is done
        refused(web.client().post(WF + "/handoffs/" + toAds + "/withdraw", null), "PERMISSION_DENIED");
        ok(manager.client().post(WF + "/handoffs/" + toAds + "/withdraw", null));
        assertThat(st(images)).isEqualTo("DONE");
    }

    // ---------------------------------------------------------------- issues

    @Test
    void issuesAreRepairedByTheOwnerAndClosedBySomebodyElse() throws Exception {
        String t = taskId(ok(manager.client().post(WF + "/tasks", task("SYS", null, rnd, manager))));
        Map<String, Object> base = new HashMap<>(Map.of("taskId", t, "detectedAt", "POST_LAUNCH", "errorCode", "WRONG_PRICE", "severity", "CRITICAL",
                "description", "Giá variant L sai"));
        refused(content.client().post(WF + "/issues", with(base, "dueDate", "2026-12-14")), "DUE_BEFORE_DETECTED"); // T28-10
        refused(content.client().post(WF + "/issues", with(base, "taskId", UUID.randomUUID())), "TASK_NOT_FOUND"); // T28-13
        refused(content.client().post(WF + "/issues", with(base, "ownerId", web.userId())), "PERMISSION_DENIED");
        JsonNode i = ok(content.client().post(WF + "/issues", base));
        assertThat(i.get("escalation").asString()).isEqualTo("LEADER"); // T28-04: critical is escalated from the start
        String path = WF + "/issues/" + i.get("id").asString();

        refused(manager.client().post(path + "/wont-fix", Map.of("reason", "Kệ")), "CRITICAL_WONT_FIX"); // T28-09
        refused(content.client().post(path + "/repaired", Map.of("rootCause", "x", "repairAction", "y")), "NOT_ISSUE_OWNER");
        refused(rnd.client().post(path + "/repaired", Map.of("repairAction", "y")), "VALIDATION_FAILED"); // T28-07
        refused(manager.client().post(path + "/recheck", Map.of("passed", true)), "NOT_REPAIRED"); // T28-05
        ok(content.client().post(path + "/escalate", Map.of("level", "DIRECTOR", "reason", "Đã bán 3 đơn sai giá")));
        ok(rnd.client().post(path + "/start", null));
        ok(rnd.client().post(path + "/repaired", Map.of("rootCause", "Nhập nhầm cột", "repairAction", "Sửa giá, rà lại 12 SKU")));
        refused(rnd.client().post(path + "/recheck", Map.of("passed", true)), "SELF_RECHECK"); // T28-06
        refused(web.client().post(path + "/recheck", Map.of("passed", true)), "RECHECK_NOT_ALLOWED");
        refused(content.client().post(path + "/recheck", Map.of("passed", false)), "NOTE_REQUIRED");
        assertThat(ok(content.client().post(path + "/recheck", Map.of("passed", false, "note", "SKU RED vẫn sai"))).get("status").asString()).isEqualTo("IN_REPAIR");
        clock.setNow(Instant.parse("2026-12-16T03:00:00Z"));
        assertThat(ok(owner.get(WF + "/issues")).get(0).get("overdue").asBoolean()).isTrue(); // T28-11
        ok(rnd.client().post(path + "/repaired", Map.of("rootCause", "Nhập nhầm cột", "repairAction", "Sửa cả SKU RED")));
        JsonNode closed = ok(content.client().post(path + "/recheck", Map.of("passed", true)));
        assertThat(closed.get("status").asString()).isEqualTo("CLOSED");
        assertThat(closed.get("daysOpen").asInt()).isEqualTo(1); // T28-02
        assertThat(closed.get("closedOn").asString()).isEqualTo("2026-12-16"); // T28-08
        refused(content.client().post(path + "/escalate", Map.of("level", "LEADER", "reason", "x")), "INVALID_STATUS");

        JsonNode minor = ok(content.client().post(WF + "/issues", with(base, "severity", "MINOR")));
        String m = WF + "/issues/" + minor.get("id").asString();
        refused(content.client().post(m + "/wont-fix", Map.of("reason", "x")), "APPROVER_REQUIRED");
        refused(content.client().put(m + "/owner", Map.of("ownerId", web.userId(), "dueDate", "2026-12-18")), "PERMISSION_DENIED");
        ok(manager.client().put(m + "/owner", Map.of("ownerId", web.userId(), "dueDate", "2026-12-18")));
        ok(manager.client().post(m + "/wont-fix", Map.of("reason", "Không ảnh hưởng")));
        assertThat(ok(owner.get(WF + "/issues")).size()).isZero();
        assertThat(ok(owner.get(WF + "/issues?closed=true")).size()).isEqualTo(2);
    }

    @Test
    void anOpenMajorIssueKeepsTheOutputFromBeingApproved() throws Exception {
        String t = taskId(ok(manager.client().post(WF + "/tasks", task("SYS", null, rnd, manager))));
        ok(act(rnd, t, "start", null));
        ok(act(rnd, t, "submit", Map.of("outputLink", "https://x", "outputVersion", "V01")));
        ok(act(manager, t, "qc", Map.of()));
        ok(content.client().post(WF + "/issues", Map.of("taskId", t, "detectedAt", "AI_QC", "errorCode", "COPYRIGHT_RISK", "severity", "MAJOR", "description",
                "Ảnh nền chưa có giấy phép")));
        refused(act(director, t, "decision", Map.of("decision", "APPROVED")), "APPROVED_WITH_CRITICAL_MAJOR");
        JsonNode back = ok(act(director, t, "decision", Map.of("decision", "REVISION_REQUIRED", "comments", "Đổi ảnh nền")));
        assertThat(back.get("task").get("status").asString()).isEqualTo("REVISION");
        assertThat(wait(ok(owner.get(WF + "/overview")), "ISSUE").get("on").asString()).isEqualTo("RND");
    }

    // ---------------------------------------------------------------- C3 Go-Live

    @Test
    void goLiveNeedsEveryDepartmentIndependentApprovalsAndTheDirector() throws Exception {
        UUID p = product("STK-12", true);
        String base = WF + "/products/" + p;
        Map<String, Object> pass = Map.of("status", "PASS", "evidenceForm", "F17", "evidence", "F17-ROW-01");
        refused(web.client().put(base + "/c3/W1", pass), "C2_NOT_COMPLETE");
        completeC2(p);
        refused(content.client().put(base + "/c3/W1", pass), "C3_WRONG_DEPARTMENT"); // T27-27
        refused(web.client().put(base + "/c3/X2", pass), "C3_WRONG_DEPARTMENT");
        refused(web.client().put(base + "/c3/W1", Map.of("status", "PASS")), "PASS_NO_EVIDENCE"); // T27-25
        refused(web.client().put(base + "/c3/W5", Map.of("status", "NA", "note", "x")), "C3_NA_NOT_ALLOWED"); // T27-28
        refused(web.client().put(base + "/c3/W4", Map.of("status", "NA")), "NOTE_REQUIRED");
        refused(web.client().post(base + "/c3/submit", null), "PUBLISH_APPROVED_NOT_ELIGIBLE");

        // T27-16 / 17: the publish part is enough for the web, not for ads
        for (String c : List.of("M1", "M2", "M3")) ok(content.client().put(base + "/c3/" + c, pass));
        for (String c : List.of("I1", "I2", "I3", "I4")) ok(designer.client().put(base + "/c3/" + c, pass));
        for (String c : List.of("W1", "W2", "W3")) ok(web.client().put(base + "/c3/" + c, pass));
        ok(web.client().put(base + "/c3/W4", Map.of("status", "NA", "note", "Không có khuyến mãi"))); // T27-24
        refused(manager.client().post(base + "/c3/approve-web", null), "C3_NOT_SUBMITTED");
        ok(manager.client().post(base + "/c3/submit", null));
        refused(manager.client().post(base + "/c3/approve-web", null), "SELF_APPROVAL_FORBIDDEN");
        refused(web.client().post(base + "/c3/approve-web", null), "APPROVER_REQUIRED");
        refused(director.client().post(base + "/c3/approve-ads", null), "ADS_APPROVED_NOT_ELIGIBLE"); // T27-18
        refused(director.client().post(base + "/launch", Map.of("decision", "GO_ORGANIC", "reason", "Bán trước")), "WEB_APPROVAL_REQUIRED");
        ok(director.client().post(base + "/c3/approve-web", null));
        refused(manager.client().post(base + "/launch", Map.of("decision", "GO_ORGANIC", "reason", "Bán trước")), "DIRECTOR_REQUIRED");
        refused(director.client().post(base + "/launch", Map.of("decision", "GO", "reason", "Đủ")), "ADS_APPROVAL_REQUIRED"); // T27-19
        refused(director.client().post(base + "/launch", Map.of("decision", "HOLD", "reason", "Chờ CPA")), "REVIEW_DATE_REQUIRED");
        ok(director.client().post(base + "/launch", Map.of("decision", "HOLD", "reason", "Chờ CPA", "reviewDate", "2026-12-20")));

        // an open critical issue of the product keeps it from being launched
        String r = taskId(ok(manager.client().post(WF + "/tasks", task("RND", p, rnd, manager))));
        String iss = WF + "/issues/" + ok(web.client().post(WF + "/issues", Map.of("taskId", r, "detectedAt", "HANDOFF", "errorCode", "WRONG_PRICE", "severity", "CRITICAL",
                "description", "Giá chưa chốt"))).get("id").asString();
        refused(director.client().post(base + "/launch", Map.of("decision", "GO_ORGANIC", "reason", "Bán trước")), "CRITICAL_ISSUES_OPEN");
        ok(rnd.client().post(iss + "/repaired", Map.of("rootCause", "Chưa duyệt giá", "repairAction", "Đã chốt giá")));
        ok(web.client().post(iss + "/recheck", Map.of("passed", true)));
        JsonNode organic = ok(director.client().post(base + "/launch", Map.of("decision", "GO_ORGANIC", "reason", "Bán trước")));
        assertThat(organic.get("webEligible").asBoolean()).isTrue();
        assertThat(organic.get("adsEligible").asBoolean()).isFalse();

        // T27-14: all 19 → ads
        for (String c : List.of("W5", "W6")) ok(web.client().put(base + "/c3/" + c, pass));
        for (String c : List.of("A1", "A2", "A3", "A4")) ok(manager.client().put(base + "/c3/" + c, pass));
        ok(manager.client().put(base + "/c3/X1", pass));
        ok(director.client().put(base + "/c3/X2", pass));
        ok(director.client().post(base + "/c3/approve-ads", null));
        JsonNode go = ok(director.client().post(base + "/launch", Map.of("decision", "GO", "reason", "Đủ 19 mục")));
        assertThat(go.get("adsEligible").asBoolean()).isTrue();
        assertThat(go.get("product").get("c3Ok").asInt()).isEqualTo(19);
        assertThat(go.get("product").get("stage").asString()).isEqualTo("ADS_READY");

        // tracking breaks: ads stop being allowed, selling goes on; a wrong price stops both
        JsonNode broken = ok(web.client().put(base + "/c3/W6", Map.of("status", "FAIL", "note", "Pixel không nhận Purchase")));
        assertThat(broken.get("c3").get("decision").asString()).isEqualTo("GO_ORGANIC");
        assertThat(broken.get("adsEligible").asBoolean()).isFalse();
        JsonNode stopped = ok(web.client().put(base + "/c3/W1", Map.of("status", "FAIL", "note", "Sai giá")));
        assertThat(stopped.get("c3").get("decision").isNull()).isTrue();
        assertThat(stopped.get("webEligible").asBoolean()).isFalse();
    }

    // ---------------------------------------------------------------- coordination page

    @Test
    void theOverviewShowsWhoWaitsForWhom() throws Exception {
        UUID p = product("STK-13", true);
        ok(manager.client().post(WF + "/tasks", task("CNT", p, content, manager)));
        String first = taskId(ok(manager.client().post(WF + "/tasks", task("SYS", null, rnd, manager))));
        ok(manager.client().post(WF + "/tasks", with(task("SYS", null, designer, manager), "dependsOnId", first)));
        JsonNode o = ok(content.client().get(WF + "/overview"));
        assertThat(wait(o, "C2").get("waiting").asString()).isEqualTo("CNT");
        assertThat(wait(o, "C2").get("on").asString()).isEqualTo("RND");
        assertThat(wait(o, "TASK").get("detail").asString()).startsWith("TSK-SYS-261215-01");
        assertThat(o.get("totals").get("blocked").asInt()).isEqualTo(1);
        assertThat(o.get("totals").get("onTimePercent").isNull()).isTrue();

        ok(act(rnd, first, "start", null));
        ok(act(rnd, first, "submit", Map.of("outputLink", "https://x", "outputVersion", "V01")));
        o = ok(content.client().get(WF + "/overview"));
        assertThat(wait(o, "QC").get("number").asString()).isEqualTo("TSK-SYS-261215-01");
        assertThat(find(o.get("people"), "userId", manager.userId().toString()).get("toCheck").asInt()).isEqualTo(1);
        clock.setNow(Instant.parse("2026-12-20T03:00:00Z"));
        o = ok(content.client().get(WF + "/overview"));
        assertThat(o.get("totals").get("overdue").asInt()).isEqualTo(3);
        assertThat(o.get("waits").get(0).get("overdue").asBoolean()).isTrue();

        Client stranger = loginNew("coord-stranger", true);
        Client other = stranger.in(createCompany(stranger, "Công ty khác"));
        assertThat(ok(other.get(WF + "/overview")).get("waits").size()).isZero();
        assertThat(ok(other.get(WF + "/handoffs?taskId=" + first)).size()).isZero();
        Member employee = addMember("coord-employee", List.of(companyRole("EMPLOYEE")));
        assertThat(status(employee.client().get(WF + "/overview"))).isEqualTo(403);
        assertThat(status(employee.client().get(WF + "/issues"))).isEqualTo(403);
    }
}
