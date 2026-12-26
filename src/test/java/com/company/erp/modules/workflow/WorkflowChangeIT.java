package com.company.erp.modules.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/** Changes to data other departments already use (SYS-05 step 9). */
class WorkflowChangeIT extends WorkflowTest {

    private static Map<String, Object> party(String dept, String impact, Member who) {
        Map<String, Object> m = new HashMap<>(Map.of("department", dept, "impact", impact, "note", "Cập nhật giá trên trang"));
        if (who != null) m.putAll(Map.of("assigneeId", who.userId(), "deadline", "2026-12-16"));
        return m;
    }

    private static Map<String, Object> change(String kind, List<Map<String, Object>> parties) {
        return Map.of("sourceDepartment", "RND", "kind", kind, "description", "Giá size L", "oldValue", "30.31 USD", "newValue", "27.99 USD",
                "effectiveDate", "2026-12-20", "versionRef", "V02", "liveImpact", false, "parties", parties);
    }

    /** R&D handed its price list to Website; Content works on the product, too. */
    private UUID handedOver(String code) throws Exception {
        UUID p = product(code, true);
        completeC2(p);
        String t = taskId(ok(manager.client().post(WF + "/tasks", task("RND", p, rnd, manager))));
        runToApproved(t, rnd, manager, director);
        String h = ok(rnd.client().post(WF + "/tasks/" + t + "/handoffs", Map.of("code", "H03", "toDepartment", "WEB", "receiverId", web.userId(), "quantity", "1 bảng giá",
                "limitations", "Không có", "packageComplete", true))).get("id").asString();
        ok(web.client().post(WF + "/handoffs/" + h + "/receipt", Map.of("accept", true, "passedChecks", List.of(1, 2, 3, 4, 5, 6, 7))));
        ok(manager.client().post(WF + "/tasks", task("CNT", p, content, manager)));
        return p;
    }

    private List<String> kinds(Member m) throws Exception {
        List<String> out = new java.util.ArrayList<>();
        for (JsonNode n : ok(m.client().get("/api/v1/notifications?size=100")).get("items")) {
            if (n.get("kind").asString().startsWith("CHANGE_")) out.add(n.get("kind").asString());
        }
        return out;
    }

    @Test
    void anApprovedPriceChangeGivesEveryAffectedDepartmentWorkAndHoldsTheLaunch() throws Exception {
        UUID p = handedOver("CHG-1");
        JsonNode users = ok(rnd.client().get(WF + "/products/" + p + "/users?source=RND"));
        assertThat(users.valueStream().map(u -> u.get("department").asString()).toList()).containsExactly("CNT", "WEB");
        assertThat(users.get(1).get("uses").get(0).asString()).startsWith("H03 · ");

        String url = WF + "/products/" + p + "/changes";
        refused(rnd.client().post(url, change("PRICE", List.of(party("WEB", "YES", web)))), "CHANGE_PARTIES_MISSING");
        JsonNode c = ok(rnd.client().post(url, change("PRICE", List.of(party("WEB", "YES", web), party("CNT", "NO", null)))));
        String id = WF + "/changes/" + c.get("id").asString();
        assertThat(c.get("critical").asBoolean()).isTrue(); // a price always is
        assertThat(kinds(manager)).containsExactly("CHANGE_PROPOSED");
        assertThat(kinds(web)).isEmpty(); // nobody is told before the approval
        refused(rnd.client().post(id + "/approve", null), "APPROVER_REQUIRED");

        JsonNode done = ok(manager.client().post(id + "/approve", null));
        assertThat(done.get("pending").asInt()).isEqualTo(1);
        JsonNode line = done.get("parties").get(1);
        assertThat(line.get("department").asString()).isEqualTo("WEB");
        String t = line.get("taskId").asString();
        JsonNode task = ok(web.client().get(WF + "/tasks/" + t)).get("task");
        assertThat(task.get("taskType").asString()).isEqualTo("REPAIR");
        assertThat(task.get("priority").asString()).isEqualTo("P1");
        assertThat(task.get("assigneeId").asString()).isEqualTo(web.userId().toString());
        assertThat(task.get("notes").asString()).contains("30.31 USD → 27.99 USD", "2026-12-20", "V02", "Cập nhật giá trên trang");
        assertThat(kinds(web)).containsExactly("CHANGE_TASK");
        assertThat(kinds(content)).containsExactly("CHANGE_APPROVED"); // no work, but told
        assertThat(kinds(director)).contains("CHANGE_CRITICAL");
        assertThat(kinds(rnd)).containsExactly("CHANGE_APPROVED");
        refused(manager.client().post(id + "/approve", null), "INVALID_STATUS");

        Map<String, Object> go = Map.of("decision", "GO", "reason", "Bán");
        refused(director.client().post(WF + "/products/" + p + "/launch", go), "CRITICAL_CHANGES_OPEN");
        runToApproved(t, web, manager, director);
        assertThat(ok(rnd.client().get(WF + "/changes?productId=" + p)).get(0).get("pending").asInt()).isZero();
        assertThat(code(director.client().post(WF + "/products/" + p + "/launch", go))).isNotEqualTo("CRITICAL_CHANGES_OPEN");
    }

    @Test
    void onlyTheOwnerProposesAndSomebodyElseDecides() throws Exception {
        UUID p = handedOver("CHG-2");
        String url = WF + "/products/" + p + "/changes";
        List<Map<String, Object>> parties = List.of(party("WEB", "CHECK", web), party("CNT", "YES", content));
        assertThat(status(web.client().post(url, change("SPEC", parties)))).isEqualTo(403); // not Website's data
        refused(rnd.client().post(url, change("SPEC", List.of(party("WEB", "YES", ads), party("CNT", "YES", content)))), "RECEIVER_NOT_IN_DEPARTMENT");
        refused(rnd.client().post(url, change("SPEC", List.of(party("WEB", "NO", null), party("CNT", "NO", null)))), "CHANGE_NO_IMPACT");
        refused(rnd.client().post(url, with(change("SPEC", parties), "newValue", "30.31 USD")), "CHANGE_NOTHING");
        refused(rnd.client().post(WF + "/products/" + product("CHG-3", true) + "/changes", change("SPEC", parties)), "CHANGE_NOT_NEEDED");

        JsonNode own = ok(manager.client().post(url, change("SPEC", parties)));
        assertThat(own.get("critical").asBoolean()).isFalse();
        refused(manager.client().post(WF + "/changes/" + own.get("id").asString() + "/approve", null), "SELF_APPROVAL_FORBIDDEN");
        ok(manager.client().post(WF + "/changes/" + own.get("id").asString() + "/withdraw", null));

        String id = WF + "/changes/" + ok(rnd.client().post(url, change("SPEC", parties))).get("id").asString();
        assertThat(ok(director.client().post(id + "/reject", Map.of("reason", "Chưa chốt với xưởng"))).get("status").asString()).isEqualTo("REJECTED");
        assertThat(kinds(rnd)).contains("CHANGE_REJECTED");
        assertThat(kinds(web)).isEmpty();
        assertThat(ok(web.client().get(WF + "/tasks?productId=" + p)).valueStream().filter(x -> x.get("taskType").asString().equals("REPAIR")).count()).isZero();

        String again = WF + "/changes/" + ok(rnd.client().post(url, change("SPEC", parties))).get("id").asString();
        JsonNode both = ok(director.client().post(again + "/approve", null));
        assertThat(both.get("pending").asInt()).isEqualTo(2);
        assertThat(ok(director.client().get(WF + "/changes")).size()).isEqualTo(3);

        Client stranger = loginNew("change-stranger", true);
        Client other = stranger.in(createCompany(stranger, "Công ty khác"));
        assertThat(ok(other.get(WF + "/changes")).size()).isZero();
        assertThat(status(other.post(again + "/withdraw", null))).isEqualTo(404);
    }
}
