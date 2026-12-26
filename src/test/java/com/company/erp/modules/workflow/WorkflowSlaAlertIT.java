package com.company.erp.modules.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.company.erp.modules.workflow.application.SlaAlertService;

import tools.jackson.databind.JsonNode;

/** Who is told about work beyond its SLA, once, and only during working hours (08:30-17:30, Monday to Friday). It is Tuesday 10:00. */
class WorkflowSlaAlertIT extends WorkflowTest {

    private static final String N = "/api/v1/notifications";

    @Autowired
    private SlaAlertService alerts;

    @Autowired
    private JdbcTemplate jdbc;

    /** Runs the check at a time in Vietnam. */
    private void checkAt(String localDateTime) {
        clock.setNow(Instant.parse(localDateTime + ":00+07:00"));
        alerts.alert(companyId);
    }

    /** The SLA notices of a person since the last look. */
    private List<JsonNode> news(Member m) throws Exception {
        List<JsonNode> out = new ArrayList<>();
        for (JsonNode n : ok(m.client().get(N + "?unread=true&size=100")).get("items")) {
            if (n.get("kind").asString().startsWith("SLA_")) out.add(n);
        }
        m.client().post(N + "/read-all?upTo=" + Long.MAX_VALUE, null);
        return out;
    }

    private List<String> kinds(Member m) throws Exception {
        return news(m).stream().map(n -> n.get("kind").asString()).toList();
    }

    private String create(Map<String, Object> task) throws Exception {
        return taskId(ok(manager.client().post(WF + "/tasks", task)));
    }

    /** A picture task the content colleague checks. */
    private Map<String, Object> image() throws Exception {
        UUID p = product("STK-10", true);
        completeC2(p);
        return with(task("IMV", p, designer, content), "sopRef", "MKT-IV01");
    }

    @Test
    void thePersonAndTheOperationsManagerAreToldOnce() throws Exception {
        String t = create(task("RND", null, rnd, manager));
        checkAt("2026-12-15T11:59");
        assertThat(news(rnd)).isEmpty();
        checkAt("2026-12-15T12:05");
        checkAt("2026-12-15T12:15");
        List<JsonNode> mine = news(rnd);
        assertThat(mine).hasSize(1);
        assertThat(mine.getFirst().get("kind").asString()).isEqualTo("SLA_LATE");
        assertThat(mine.getFirst().get("subjectId").asString()).isEqualTo(t);
        JsonNode p = mine.getFirst().get("params");
        assertThat(List.of(p.get("sla").asString(), p.get("limit").asString(), p.get("unit").asString(), p.get("name").asString()))
                .containsExactly("S00-01", "2", "HOURS", "Việc RND");
        assertThat(p.has("person")).isFalse();
        List<JsonNode> team = news(manager);
        assertThat(team).hasSize(1);
        assertThat(team.getFirst().get("kind").asString()).isEqualTo("SLA_LATE_TEAM");
        assertThat(team.getFirst().get("params").get("person").asString()).isEqualTo("Member rnd");
        for (Member m : List.of(director, content, designer, web, ads)) assertThat(news(m)).isEmpty();
        checkAt("2026-12-16T10:00");
        assertThat(news(rnd)).isEmpty();
    }

    @Test
    void lateApprovalsGoToTheDirectorAndCountAnewInEachRound() throws Exception {
        String t = create(with(image(), "approverId", manager.userId()));
        ok(act(designer, t, "start", null));
        ok(act(designer, t, "submit", Map.of("outputLink", "https://drive.example/x", "outputVersion", "V01")));
        ok(act(content, t, "qc", Map.of()));
        checkAt("2026-12-15T14:05");
        JsonNode mine = news(manager).getFirst();
        assertThat(mine.get("kind").asString()).isEqualTo("SLA_LATE"); // his own step: not a second time as the manager
        assertThat(mine.get("params").get("sla").asString()).isEqualTo("S01-01");
        assertThat(kinds(director)).containsExactly("SLA_LATE_TEAM");
        assertThat(news(designer)).isEmpty();

        ok(act(manager, t, "decision", Map.of("decision", "REVISION_REQUIRED", "comments", "Bổ sung nguồn")));
        ok(act(designer, t, "submit", Map.of("outputLink", "https://drive.example/x", "outputVersion", "V02")));
        ok(act(content, t, "qc", Map.of()));
        checkAt("2026-12-15T15:00");
        assertThat(news(manager)).isEmpty();
        checkAt("2026-12-16T10:00");
        assertThat(kinds(manager)).containsExactly("SLA_LATE");
        assertThat(kinds(director)).containsExactly("SLA_LATE_TEAM");
    }

    @Test
    void withoutANamedApproverEverybodyWhoMayDecideIsTold() throws Exception {
        String t = create(image());
        ok(act(designer, t, "start", null));
        ok(act(designer, t, "submit", Map.of("outputLink", "https://drive.example/x", "outputVersion", "V01")));
        ok(act(content, t, "qc", Map.of()));
        checkAt("2026-12-15T14:05");
        assertThat(kinds(manager)).containsExactly("SLA_LATE");
        assertThat(kinds(director)).containsExactly("SLA_LATE");
    }

    @Test
    void nobodyIsToldOutsideWorkingHours() throws Exception {
        ok(owner.post("/api/v1/attendance/holidays", Map.of("date", "2026-12-16", "name", "Nghỉ công ty")));
        create(task("RND", null, rnd, manager));
        checkAt("2026-12-15T17:30");
        checkAt("2026-12-16T10:00");
        checkAt("2026-12-17T08:29");
        assertThat(news(rnd)).isEmpty();
        checkAt("2026-12-17T08:30");
        assertThat(kinds(rnd)).containsExactly("SLA_LATE");
    }

    @Test
    void theHoursAreTheCompanysOwn() throws Exception {
        List<String> days = List.of("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY");
        JsonNode saved = ok(owner.put("/api/v1/attendance/schedule", Map.of("workStart", "07:00", "workEnd", "11:00", "lateGraceMinutes", 5, "workDays", days)));
        assertThat(saved.get("workDays").size()).isEqualTo(7);
        assertThat(jdbc.queryForObject("select work_start::text from work_schedules where company_id = ?", String.class, companyId)).isEqualTo("07:00:00");
        create(with(task("RND", null, rnd, manager), "startDate", "2026-12-19", "deadline", "2026-12-22")); // a Saturday
        checkAt("2026-12-19T08:59");
        assertThat(news(rnd)).isEmpty();
        checkAt("2026-12-19T09:05");
        assertThat(kinds(rnd)).containsExactly("SLA_LATE");
    }

    @Test
    void severalAtOnceMakeOneNotice() throws Exception {
        create(task("RND", null, rnd, manager));
        create(task("RND", null, rnd, manager));
        create(task("SYS", null, web, manager));
        checkAt("2026-12-15T12:05");
        JsonNode mine = news(rnd).getFirst();
        assertThat(mine.get("kind").asString()).isEqualTo("SLA_LATE_MANY");
        assertThat(mine.get("params").get("count").asString()).isEqualTo("2");
        assertThat(mine.get("subjectId").isNull()).isTrue();
        assertThat(kinds(web)).containsExactly("SLA_LATE");
        List<JsonNode> team = news(manager);
        assertThat(team).hasSize(1);
        assertThat(team.getFirst().get("kind").asString()).isEqualTo("SLA_LATE_TEAM_MANY");
        assertThat(team.getFirst().get("params").get("count").asString()).isEqualTo("3");
    }

    @Test
    void aRetiredSlaTellsNobody() throws Exception {
        create(task("RND", null, rnd, manager));
        Map<String, Object> body = new HashMap<>(Map.of("status", "RETIRED"));
        body.put("version", null);
        ok(manager.client().put(WF + "/metrics/S00-01/status", body));
        checkAt("2026-12-15T12:05");
        assertThat(news(rnd)).isEmpty();
        assertThat(news(manager)).isEmpty();
    }
}
