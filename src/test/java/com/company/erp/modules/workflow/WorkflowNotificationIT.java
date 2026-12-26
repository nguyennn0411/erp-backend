package com.company.erp.modules.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.company.erp.modules.workflow.application.ReminderService;

import tools.jackson.databind.JsonNode;

/** Who is told what, and that an inbox belongs to one person in one company. */
class WorkflowNotificationIT extends WorkflowTest {

    private static final String N = "/api/v1/notifications";
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    ReminderService reminders;

    /** Unread kinds, the latest first; reading them empties the inbox for the next step. */
    private List<String> news(Member m) throws Exception {
        List<String> kinds = new ArrayList<>();
        for (JsonNode n : inbox(m)) {
            kinds.add(n.get("kind").asString());
            assertThat(status(m.client().post(N + "/" + n.get("id").asString() + "/read", null))).isEqualTo(204);
        }
        return kinds;
    }

    private JsonNode inbox(Member m) throws Exception {
        return ok(m.client().get(N + "?unread=true&size=100")).get("items");
    }

    private void nobodyElse(Member... members) throws Exception {
        for (Member m : members) assertThat(inbox(m)).isEmpty();
    }

    @Test
    void eachStepOfATaskTellsWhoHasToActNext() throws Exception {
        String t = taskId(ok(manager.client().post(WF + "/tasks", task("SYS", null, rnd, manager))));
        JsonNode first = inbox(rnd).get(0);
        assertThat(first.get("kind").asString()).isEqualTo("TASK_ASSIGNED");
        assertThat(first.get("subjectId").asString()).isEqualTo(t);
        assertThat(first.get("params").get("actor").asString()).isEqualTo("Member manager");
        assertThat(first.get("params").get("name").asString()).isEqualTo("Việc SYS");
        assertThat(first.get("params").get("date").asString()).isEqualTo("2026-12-18");
        assertThat(news(rnd)).containsExactly("TASK_ASSIGNED");

        String next = taskId(ok(manager.client().post(WF + "/tasks", with(task("SYS", null, designer, manager), "dependsOnId", t))));
        assertThat(news(designer)).containsExactly("TASK_ASSIGNED");
        ok(act(rnd, t, "start", null));
        Map<String, Object> output = Map.of("outputLink", "https://x", "outputVersion", "V01");
        ok(act(rnd, t, "submit", output));
        assertThat(news(manager)).containsExactly("QC_REQUESTED");
        ok(act(manager, t, "qc", Map.of("issues", List.of(Map.of("errorCode", "WRONG_COLOR", "severity", "CRITICAL", "description", "Sai màu cổ tất")))));
        JsonNode returned = inbox(rnd).get(0);
        assertThat(returned.get("params").get("detail").asString()).isEqualTo("Sai màu cổ tất"); // no comment: the errors say why
        assertThat(news(rnd)).containsExactly("TASK_RETURNED"); // one message, not another one per error
        nobodyElse(manager); // found the critical error himself, so he is not told about it

        String iss = WF + "/issues/" + ok(rnd.client().get(WF + "/issues?mine=true")).get(0).get("id").asString();
        ok(rnd.client().post(iss + "/repaired", Map.of("rootCause", "Nhầm mã", "repairAction", "Đổi mã")));
        assertThat(news(manager)).containsExactly("ISSUE_RECHECK");
        ok(manager.client().post(iss + "/recheck", Map.of("passed", false, "note", "Vẫn sai")));
        assertThat(news(rnd)).containsExactly("ISSUE_REOPENED");
        ok(rnd.client().post(iss + "/repaired", Map.of("rootCause", "Nhầm mã", "repairAction", "Đổi mã")));
        ok(manager.client().post(iss + "/recheck", Map.of("passed", true)));
        assertThat(news(rnd)).containsExactly("ISSUE_CLOSED");
        news(manager);
        ok(act(rnd, t, "submit", with(output, "outputVersion", "V02")));
        ok(act(manager, t, "qc", Map.of()));
        assertThat(news(manager)).contains("QC_REQUESTED").doesNotContain("APPROVAL_REQUESTED"); // his own step
        assertThat(news(director)).containsExactly("APPROVAL_REQUESTED");
        ok(act(director, t, "decision", Map.of("decision", "APPROVED")));
        assertThat(news(rnd)).containsExactly("TASK_APPROVED");
        assertThat(news(designer)).containsExactly("TASK_UNBLOCKED"); // the task waiting for it can start

        ok(act(designer, next, "block", Map.of("kind", "EXTERNAL", "reason", "Chờ nhà in")));
        assertThat(news(manager)).containsExactly("TASK_BLOCKED");
        ok(act(manager, next, "cancel", Map.of("reason", "Không cần nữa")));
        assertThat(news(designer)).containsExactly("TASK_CANCELLED");
        nobodyElse(content, web, ads);
    }

    @Test
    void handOffsTellReceiversAndSender() throws Exception {
        UUID p = product("STK-21", true);
        completeC2(p);
        String t = taskId(ok(manager.client().post(WF + "/tasks", task("IMV", p, designer, manager))));
        runToApproved(t, designer, manager, director);
        for (Member m : List.of(designer, manager, director, web, ads, rnd, content)) news(m);
        Map<String, Object> body = Map.of("code", "H06", "toDepartment", "WEB", "receiverId", web.userId(), "quantity", "8 ảnh", "limitations", "Không có",
                "packageComplete", true);
        String toWeb = ok(designer.client().post(WF + "/tasks/" + t + "/handoffs", body)).get("id").asString();
        String toAds = ok(designer.client().post(WF + "/tasks/" + t + "/handoffs", with(body, "code", "H07", "toDepartment", "ADS", "receiverId", ads.userId())))
                .get("id").asString();
        JsonNode sent = inbox(web).get(0);
        assertThat(sent.get("kind").asString()).isEqualTo("HANDOFF_SENT");
        assertThat(sent.get("params").get("from").asString()).isEqualTo("IMV");
        assertThat(sent.get("params").get("product").asString()).isEqualTo("STK-21");
        assertThat(news(web)).containsExactly("HANDOFF_SENT");
        assertThat(news(ads)).containsExactly("HANDOFF_SENT");

        ok(web.client().post(WF + "/handoffs/" + toWeb + "/receipt", Map.of("accept", true, "passedChecks", List.of(1, 2, 3, 4, 5, 6, 7))));
        assertThat(news(designer)).containsExactly("HANDOFF_ACCEPTED");
        // refused actions tell nobody
        assertThat(status(ads.client().post(WF + "/handoffs/" + toAds + "/receipt", Map.of("accept", false, "comments", "x")))).isEqualTo(400);
        nobodyElse(designer, web);
        ok(ads.client().post(WF + "/handoffs/" + toAds + "/receipt", Map.of("accept", false, "issues",
                List.of(Map.of("errorCode", "MISSING_INPUT", "severity", "MAJOR", "description", "Thiếu tỷ lệ 9:16")))));
        assertThat(inbox(designer).get(0).get("params").get("detail").asString()).isEqualTo("Thiếu tỷ lệ 9:16");
        assertThat(news(designer)).containsExactly("HANDOFF_RETURNED");
        assertThat(news(web)).containsExactly("HANDOFF_SUPERSEDED"); // must stop using the version it accepted
    }

    @Test
    void gatesTellApproversAndTheTeam() throws Exception {
        UUID p = product("STK-22", true);
        ok(manager.client().post(WF + "/tasks", task("CNT", p, content, manager)));
        assertThat(news(content)).containsExactly("TASK_ASSIGNED");
        ok(rnd.client().post(WF + "/products/" + p + "/questions", Map.of("question", "Có size trẻ em?", "askedTo", "Xưởng")));
        nobodyElse(rnd); // the only one in R&D asked it
        String q = ok(manager.client().get(WF + "/products/" + p)).get("questions").get(0).get("id").asString();
        ok(manager.client().post(WF + "/questions/" + q + "/answer", Map.of("answer", "Không")));
        assertThat(news(rnd)).containsExactly("C2_ANSWERED");
        completeC2(p);
        assertThat(news(content)).containsExactly("C2_APPROVED");
        ok(director.client().post(WF + "/products/" + p + "/c2/reopen", Map.of("reason", "Đổi chất liệu")));
        assertThat(news(content)).containsExactly("C2_REOPENED");
        completeC2(p);
        for (Member m : List.of(content, web, ads, rnd)) news(m);
        ok(director.client().post(WF + "/products/" + p + "/launch", Map.of("decision", "NO_GO", "reason", "Biên lợi nhuận thấp")));
        for (Member m : List.of(content, ads, rnd)) assertThat(news(m)).containsExactly("LAUNCH_NO_GO");
        assertThat(inbox(web).get(0).get("subjectType").asString()).isEqualTo("workflow_product");
        news(web);
        nobodyElse(web, ads);
    }

    @Test
    void anInboxBelongsToOnePersonInOneCompany() throws Exception {
        ok(manager.client().post(WF + "/tasks", task("SYS", null, rnd, manager)));
        ok(manager.client().post(WF + "/tasks", task("SYS", null, rnd, manager)));
        JsonNode list = ok(rnd.client().get(N));
        assertThat(ok(rnd.client().get(N + "/unread-count")).get("count").asInt()).isEqualTo(2);
        String latest = list.get("items").get(0).get("id").asString();
        long older = list.get("items").get(1).get("seq").asLong();
        assertThat(status(manager.client().post(N + "/" + latest + "/read", null))).isEqualTo(404);
        ok(manager.client().get(N));
        manager.client().post(N + "/read-all?upTo=" + Long.MAX_VALUE, null);
        assertThat(ok(rnd.client().get(N + "/unread-count")).get("count").asInt()).isEqualTo(2);

        // what arrived after the list was loaded stays unread
        assertThat(status(rnd.client().post(N + "/read-all?upTo=" + older, null))).isEqualTo(204);
        assertThat(inbox(rnd).get(0).get("id").asString()).isEqualTo(latest);
        assertThat(ok(rnd.client().get(N)).get("totalElements").asInt()).isEqualTo(2);

        Client stranger = loginNew("notify-stranger", true);
        Client other = stranger.in(createCompany(stranger, "Công ty khác"));
        assertThat(ok(other.get(N)).get("totalElements").asInt()).isZero();
        assertThat(status(other.post(N + "/" + latest + "/read", null))).isEqualTo(404);
        assertThat(status(stranger.in(null).get(N))).isBetween(400, 403);
    }

    @Test
    void oneReminderADayFromEightOClock() throws Exception {
        ok(manager.client().post(WF + "/tasks", task("SYS", null, rnd, manager)));
        ok(manager.client().post(WF + "/tasks", with(task("SYS", null, rnd, manager), "deadline", "2026-12-20")));
        news(rnd);
        clock.setNow(Instant.parse("2026-12-19T00:59:00Z")); // 07:59
        reminders.remind(companyId, ZONE);
        nobodyElse(rnd);
        clock.setNow(Instant.parse("2026-12-19T01:00:00Z"));
        reminders.remind(companyId, ZONE);
        reminders.remind(companyId, ZONE);
        JsonNode mine = inbox(rnd);
        assertThat(mine.size()).isEqualTo(1);
        assertThat(mine.get(0).get("kind").asString()).isEqualTo("DAILY_REMINDER");
        assertThat(mine.get(0).get("params").toString()).isEqualTo("{\"soon\":\"1\",\"overdue\":\"1\"}");
        assertThat(news(manager)).containsExactly("TEAM_REMINDER");
        nobodyElse(content, director, web); // nothing due, nothing sent
        clock.setNow(Instant.parse("2026-12-20T02:00:00Z"));
        reminders.remind(companyId, ZONE);
        assertThat(inbox(rnd).size()).isEqualTo(2);
    }
}
