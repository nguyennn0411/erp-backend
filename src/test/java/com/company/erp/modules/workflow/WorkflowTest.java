package com.company.erp.modules.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.web.servlet.MvcResult;

import com.company.erp.support.CompanyTest;

import tools.jackson.databind.JsonNode;

/** An operations team with the seven positions and helpers to drive tasks and the C2 gate through the API. */
abstract class WorkflowTest extends CompanyTest {

    protected static final String WF = "/api/v1/workflow";

    protected Member director;
    protected Member manager;
    protected Member rnd;
    protected Member content;
    protected Member designer;
    protected Member web;
    protected Member ads;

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

    protected Member member(String name, String role, String position, String dept, boolean review, boolean approve) throws Exception {
        Member m = addMember(name, List.of(companyRole(role)));
        ok(owner.put(WF + "/team/" + m.userId(), Map.of("roleCode", position, "department", dept, "canReview", review, "canApprove", approve)));
        return m;
    }

    protected JsonNode ok(MvcResult r) throws Exception {
        assertThat(status(r)).as(r.getResponse().getContentAsString()).isBetween(200, 201);
        return body(r);
    }

    protected void refused(MvcResult r, String code) throws Exception {
        assertThat(code(r)).as(r.getResponse().getContentAsString()).isEqualTo(code);
    }

    protected Map<String, Object> task(String dept, UUID product, Member assignee, Member reviewer) {
        Map<String, Object> m = new HashMap<>(Map.of("department", dept, "name", "Việc " + dept, "sopRef", "SOP-" + dept, "taskType", "OTHER",
                "priority", "P2", "assigneeId", assignee.userId(), "reviewerId", reviewer.userId(), "startDate", "2026-12-15",
                "deadline", "2026-12-18"));
        if (product != null) m.put("productId", product);
        return m;
    }

    protected static Map<String, Object> with(Map<String, Object> base, Object... kv) {
        Map<String, Object> m = new HashMap<>(base);
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    protected String taskId(JsonNode detail) {
        return detail.get("task").get("id").asString();
    }

    protected String st(String taskId) throws Exception {
        return ok(owner.get(WF + "/tasks/" + taskId)).get("task").get("status").asString();
    }

    protected MvcResult act(Member m, String taskId, String action, Map<String, Object> body) throws Exception {
        return m.client().post(WF + "/tasks/" + taskId + "/" + action, body);
    }

    /** start → submit → QC pass by the reviewer → approve. */
    protected void runToApproved(String id, Member assignee, Member reviewer, Member approver) throws Exception {
        ok(act(assignee, id, "start", null));
        ok(act(assignee, id, "submit", Map.of("outputLink", "https://drive.example/x", "outputVersion", "V01")));
        ok(act(reviewer, id, "qc", Map.of()));
        ok(act(approver, id, "decision", Map.of("decision", "APPROVED")));
    }

    protected UUID product(String code, boolean withSku) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("code", code, "name", "Tất Giáng Sinh " + code));
        if (withSku) body.put("erpProductId", id(owner.post("/api/v1/products", Map.of("name", "ERP " + code, "variants", List.of(Map.of("sku", code + "-L"))))));
        return UUID.fromString(ok(manager.client().post(WF + "/products", body)).get("product").get("id").asString());
    }

    protected void fillC2(UUID product) throws Exception {
        for (int i = 1; i <= 13; i++) {
            Member who = i == 9 || i == 13 ? manager : rnd;
            ok(who.client().put(WF + "/products/" + product + "/c2/" + i, Map.of("status", i == 4 ? "NA" : "OK")));
        }
    }

    protected void completeC2(UUID product) throws Exception {
        fillC2(product);
        ok(rnd.client().post(WF + "/products/" + product + "/c2/submit", null));
        ok(manager.client().post(WF + "/products/" + product + "/c2/approve", null));
    }
}
