package com.company.erp.modules.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

/** KPI-SLA-01: values per person and week, working hours, exclusions and the approval of targets. Work time is 08:30-17:30, Monday to Friday. */
class WorkflowMetricIT extends WorkflowTest {

    @Autowired
    private JdbcTemplate jdbc;

    private static final String METRICS = WF + "/metrics";
    private static final Map<String, Object> OUTPUT = Map.of("outputLink", "https://drive.example/x", "outputVersion", "V01");
    /** The clock keeps running during a test. */
    private static final Offset<Double> CLOSE = within(0.05);

    /** Moves to a time in Vietnam. */
    private void at(String localDateTime) {
        clock.setNow(Instant.parse(localDateTime + ":00+07:00"));
    }

    private JsonNode board(Member m) throws Exception {
        return ok(m.client().get(METRICS));
    }

    private static JsonNode metric(JsonNode board, String code) {
        return stream(board.get("metrics")).filter(m -> m.get("code").asString().equals(code)).findFirst().orElseThrow();
    }

    private static java.util.stream.Stream<JsonNode> stream(JsonNode n) {
        return StreamSupport.stream(n.spliterator(), false);
    }

    private static JsonNode row(JsonNode metric, String week, Member person) {
        return stream(metric.get("rows")).filter(r -> r.get("week").asString().equals(week)
                && (person == null ? r.get("userId").isNull() : person.userId().toString().equals(r.get("userId").asString()))).findFirst().orElseThrow();
    }

    private static String shown(JsonNode row) {
        return String.format(java.util.Locale.ROOT, "%.2f of %d, %d excluded, %s", row.get("value").asDouble(), row.get("sample").asInt(), row.get("excluded").asInt(),
                row.get("valid").asBoolean() ? "valid" : "not valid");
    }

    private String create(Map<String, Object> task) throws Exception {
        return taskId(ok(manager.client().post(WF + "/tasks", task)));
    }

    /** A product whose C2 is complete, so that its work can begin. */
    private UUID ready(String code) throws Exception {
        UUID p = product(code, true);
        completeC2(p);
        return p;
    }

    /** Content work that passes the first check (or not) and is accepted. */
    private void finished(UUID product, String start, String deadline, boolean firstPass) throws Exception {
        String id = create(with(task("CNT", product, content, manager), "startDate", start, "deadline", deadline));
        ok(act(content, id, "start", null));
        ok(act(content, id, "submit", OUTPUT));
        if (!firstPass) {
            ok(act(manager, id, "qc", Map.of("issues", List.of(Map.of("errorCode", "TEXT_ERROR", "severity", "MAJOR", "description", "Sai tên sản phẩm")))));
            JsonNode issue = ok(manager.client().get(WF + "/issues?taskId=" + id)).get(0);
            ok(content.client().post(WF + "/issues/" + issue.get("id").asString() + "/repaired", Map.of("rootCause", "Nhầm", "repairAction", "Sửa")));
            ok(manager.client().post(WF + "/issues/" + issue.get("id").asString() + "/recheck", Map.of("passed", true)));
            ok(act(content, id, "submit", Map.of("outputLink", "https://drive.example/x", "outputVersion", "V02")));
        }
        ok(act(manager, id, "qc", Map.of()));
        ok(act(director, id, "decision", Map.of("decision", "APPROVED")));
        ok(act(manager, id, "receive", Map.of("decision", "APPROVED")));
    }

    private MvcResult set(Member m, String code, String what, Object value, JsonNode board) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of(what, value));
        JsonNode version = metric(board, code).get("version");
        body.put("version", version.isNull() ? null : version.asLong());
        return m.client().put(METRICS + "/" + code + "/" + what, body);
    }

    @Test
    void timesCountWorkingHoursOnlyAndStartWhenTheWorkCanBegin() throws Exception {
        ok(owner.post("/api/v1/attendance/holidays", Map.of("date", "2026-12-18", "name", "Nghỉ công ty")));
        // assigned on Tuesday 10:00 but planned from Wednesday: the clock starts on Wednesday 08:30
        String image = create(with(task("IMV", ready("STK-10"), designer, content), "sopRef", "MKT-IV01", "taskType", "IMAGE", "startDate", "2026-12-16", "deadline", "2026-12-22"));
        at("2026-12-16T10:00");
        ok(act(designer, image, "start", null));
        at("2026-12-16T17:30");
        ok(act(designer, image, "block", Map.of("kind", "EXTERNAL", "reason", "Chờ ảnh nhà cung cấp")));
        at("2026-12-17T14:00");
        ok(act(designer, image, "unblock", null));
        at("2026-12-17T16:30");
        ok(act(designer, image, "submit", OUTPUT));
        // Friday is a holiday, then the weekend
        at("2026-12-21T09:30");
        JsonNode late = board(director).get("late");
        assertThat(late.size()).isZero();
        ok(act(content, image, "qc", Map.of()));
        at("2026-12-21T15:30");
        late = board(director).get("late");
        assertThat(late.size()).isEqualTo(1);
        assertThat(late.get(0).get("code").asString()).isEqualTo("S01-01");
        assertThat(late.get(0).get("value").asDouble()).isCloseTo(6, CLOSE);
        assertThat(late.get(0).get("person").isNull()).isTrue();
        ok(act(director, image, "decision", Map.of("decision", "APPROVED", "evidence", "https://drive.example/log")));

        JsonNode b = board(director);
        assertThat(b.get("late").size()).isZero();
        assertThat(row(metric(b, "S00-01"), "2026-12-14", designer).get("value").asDouble()).isCloseTo(1.5, CLOSE);
        // Wednesday 9 h and Thursday 2.5 h; the blocked time does not count
        assertThat(row(metric(b, "S03-01"), "2026-12-14", designer).get("value").asDouble()).isCloseTo(11.5 / 9, CLOSE);
        assertThat(row(metric(b, "S02-03"), "2026-12-21", content).get("value").asDouble()).isCloseTo(2, CLOSE);
        assertThat(row(metric(b, "S01-01"), "2026-12-21", director).get("value").asDouble()).isCloseTo(6, CLOSE);
        assertThat(shown(row(metric(b, "K01-02"), "2026-12-21", null))).isEqualTo("0.50 of 2, 0 excluded, not valid");
        assertThat(shown(row(metric(b, "K03-02"), "2026-12-21", designer))).isEqualTo("1.00 of 1, 0 excluded, not valid");
        assertThat(metric(b, "K03-02").get("outcome").asString()).isEqualTo("NO_DATA");
    }

    @Test
    void delaysCausedByOthersAreNotCounted() throws Exception {
        UUID product = product("STK-01", true);
        // waits for the product's C2 beyond its deadline
        String waiting = create(with(task("CNT", product, content, manager), "deadline", "2026-12-15"));
        assertThat(st(waiting)).isEqualTo("BLOCKED");
        // waits for a task that is not approved yet: not anybody's delay
        String before = create(task("RND", null, rnd, manager));
        String after = create(with(task("CNT", ready("STK-02"), content, manager), "dependsOnId", before));
        at("2026-12-16T16:30");
        assertThat(stream(board(director).get("late")).map(l -> l.get("taskId").asString())).containsExactly(before);
        completeC2(product);
        runToApproved(waiting, content, manager, director);
        ok(act(manager, waiting, "receive", Map.of("decision", "APPROVED")));
        runToApproved(before, rnd, manager, director);
        at("2026-12-17T09:30");
        ok(act(content, after, "start", null));

        JsonNode b = board(director);
        assertThat(shown(row(metric(b, "K02-01"), "2026-12-14", content))).isEqualTo("0.00 of 0, 1 excluded, not valid");
        // for the whole team only blocks from outside the company are left out
        assertThat(shown(row(metric(b, "K01-01"), "2026-12-14", null))).isEqualTo("0.00 of 1, 0 excluded, not valid");
        // after: 1 h on Wednesday and 1 h on Thursday; waiting: at once
        assertThat(row(metric(b, "S00-01"), "2026-12-14", content).get("value").asDouble()).isCloseTo(1, CLOSE);
        assertThat(row(metric(b, "S00-01"), "2026-12-14", content).get("sample").asInt()).isEqualTo(2);
    }

    @Test
    void theDirectorApprovesATargetAfterTwoValidWeeks() throws Exception {
        UUID product = ready("STK-10");
        for (int i = 0; i < 5; i++) finished(product, "2026-12-14", i == 0 ? "2026-12-14" : "2026-12-18", true);
        JsonNode b = board(director);
        assertThat(shown(row(metric(b, "K02-01"), "2026-12-14", content))).isEqualTo("0.80 of 5, 0 excluded, not valid"); // the week is still running
        assertThat(metric(b, "K02-01").get("canApprove").asBoolean()).isFalse();
        refused(set(director, "K02-01", "status", "APPROVED", b), "APPROVED_BEFORE_2_WEEKS");

        at("2026-12-22T10:00");
        for (int i = 0; i < 5; i++) finished(product, "2026-12-22", "2026-12-25", i > 0);
        b = board(director);
        assertThat(metric(b, "K02-01").get("validWeeks").asInt()).isEqualTo(1);
        refused(set(director, "K02-01", "status", "APPROVED", b), "APPROVED_BEFORE_2_WEEKS");

        at("2026-12-28T10:00");
        b = board(director);
        JsonNode onTime = metric(b, "K02-01");
        assertThat(onTime.get("validWeeks").asInt()).isEqualTo(2);
        assertThat(onTime.get("average").asDouble()).isEqualTo(0.9);
        assertThat(onTime.get("outcome").asString()).isEqualTo("BELOW");
        assertThat(onTime.get("canApprove").asBoolean()).isTrue();
        assertThat(metric(b, "K02-02").get("average").asDouble()).isEqualTo(0.9); // only the first check of each task
        assertThat(metric(b, "K02-02").get("outcome").asString()).isEqualTo("MEET");

        refused(set(manager, "K02-01", "status", "APPROVED", b), "METRIC_DIRECTOR_REQUIRED");
        refused(set(director, "K02-02", "status", "APPROVED", b), "METRIC_NOT_MEASURED");
        refused(set(manager, "K02-01", "target", 95, b), "PERCENT_OVER_100");
        refused(set(manager, "K01-02", "target", 1, b), "METRIC_TRACK_ONLY");
        JsonNode changed = ok(set(manager, "K02-01", "target", 0.9, b));
        refused(set(manager, "K02-01", "target", 0.8, b), "CONCURRENT_MODIFICATION");
        assertThat(metric(changed, "K02-01").get("outcome").asString()).isEqualTo("MEET");
        JsonNode approved = ok(set(director, "K02-01", "status", "APPROVED", changed));
        assertThat(metric(approved, "K02-01").get("approvedBy").asString()).isEqualTo("Member director");
        refused(set(manager, "K02-01", "target", 0.5, approved), "METRIC_APPROVED");
        refused(set(manager, "K02-01", "status", "MEASURING", approved), "METRIC_DIRECTOR_REQUIRED");
        ok(set(director, "K02-01", "status", "MEASURING", approved));

        // colleagues see the team's values and their own
        assertThat(metric(board(content), "K02-01").get("rows").size()).isEqualTo(2);
        JsonNode other = board(designer);
        assertThat(other.get("all").asBoolean()).isFalse();
        assertThat(metric(other, "K02-01").get("rows").size()).isZero();
        assertThat(metric(other, "K02-01").get("average").isNull()).isTrue();
        assertThat(metric(other, "K01-01").get("rows").size()).isEqualTo(2);
        assertThat(status(set(designer, "K02-01", "target", 0.1, approved))).isEqualTo(403);
    }

    @Test
    void valuesTheErpDoesNotKnowAreRecordedWithTheirSource() throws Exception {
        Map<String, Object> log = Map.of("week", "2026-12-07", "userId", designer.userId(), "value", 5.4, "sample", 27, "sourceRef", "F12 tuần 07/12");
        String path = METRICS + "/K03-01/log";
        assertThat(status(designer.client().put(path, log))).isEqualTo(403);
        refused(manager.client().put(path, with(log, "week", "2026-12-08")), "METRIC_WEEK");
        refused(manager.client().put(path, with(log, "week", "2026-12-21")), "METRIC_WEEK");
        refused(manager.client().put(METRICS + "/K02-01/log", log), "METRIC_AUTOMATIC");
        refused(manager.client().put(METRICS + "/K05-03/log", with(log, "value", 95)), "PERCENT_OVER_100");
        assertThat(status(manager.client().put(METRICS + "/K99-99/log", log))).isEqualTo(404);

        JsonNode m = metric(ok(manager.client().put(path, log)), "K03-01");
        assertThat(m.get("average").asDouble()).isEqualTo(5.4);
        assertThat(m.get("outcome").asString()).isEqualTo("MEET");
        assertThat(m.get("rows").get(0).get("log").get("recordedBy").asString()).isEqualTo("Member manager");
        refused(manager.client().put(path, log), "DUP_WEEK");
        // a small sample is kept but does not count
        m = metric(ok(manager.client().put(path, with(log, "sample", 3, "version", 0))), "K03-01");
        assertThat(m.get("validWeeks").asInt()).isZero();
        assertThat(m.get("average").isNull()).isTrue();
        String id = m.get("rows").get(0).get("log").get("id").asString();
        assertThat(status(designer.client().delete(METRICS + "/logs/" + id))).isEqualTo(403);
        assertThat(metric(ok(manager.client().delete(METRICS + "/logs/" + id)), "K03-01").get("rows").size()).isZero();
        assertThat(status(manager.client().delete(METRICS + "/logs/" + id))).isEqualTo(404);
    }

    @Test
    void workFromBeforeTheHistoryWasKeptHasNoTimes() throws Exception {
        String id = create(task("RND", null, rnd, manager));
        // as if the task had been created before the migration
        jdbc.update("delete from wf_task_events where task_id = ?::uuid", id);
        jdbc.update("update wf_tasks set created_at = '2026-12-01' where id = ?::uuid", id);
        ok(manager.client().put(WF + "/tasks/" + id, with(task("RND", null, rnd, manager), "name", "Tên mới", "version", ok(owner.get(WF + "/tasks/" + id)).get("task").get("version").asLong())));
        at("2026-12-17T10:00");
        assertThat(board(director).get("late").size()).isZero();
        ok(act(rnd, id, "start", null));
        assertThat(metric(board(director), "S00-01").get("rows").size()).isZero();
    }

    @Test
    void criticalIssuesCountFromTheDayTheyAreLate() throws Exception {
        String id = create(task("WEB", ready("STK-10"), web, manager));
        Map<String, Object> issue = Map.of("taskId", id, "detectedAt", "LEADER_QC", "errorCode", "WRONG_PRICE", "severity", "CRITICAL", "description", "Sai giá");
        String fixed = ok(manager.client().post(WF + "/issues", with(issue, "dueDate", "2026-12-16"))).get("id").asString();
        ok(manager.client().post(WF + "/issues", with(issue, "dueDate", "2026-12-16")));
        ok(web.client().post(WF + "/issues/" + fixed + "/repaired", Map.of("rootCause", "Nhầm", "repairAction", "Sửa giá")));
        ok(manager.client().post(WF + "/issues/" + fixed + "/recheck", Map.of("passed", true)));
        assertThat(shown(row(metric(board(director), "K01-03"), "2026-12-14", null))).isEqualTo("1.00 of 1, 0 excluded, not valid");
        at("2026-12-17T10:00");
        assertThat(shown(row(metric(board(director), "K01-03"), "2026-12-14", null))).isEqualTo("0.50 of 2, 0 excluded, not valid");
    }
}
