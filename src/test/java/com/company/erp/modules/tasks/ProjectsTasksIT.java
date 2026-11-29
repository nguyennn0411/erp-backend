package com.company.erp.modules.tasks;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import com.company.erp.support.CompanyTest;

import tools.jackson.databind.JsonNode;

/** Flow 5: create and assign work; project roles, status transition control, dependencies, Kanban. */
class ProjectsTasksIT extends CompanyTest {

    private Member pm;
    private Member dev;
    private Member viewer;
    private Member outsider;
    private UUID projectId;

    @BeforeEach
    void setUpProject() throws Exception {
        pm = addMember("pm", List.of(companyRole("PROJECT_MANAGER")));
        dev = addMember("dev", List.of(companyRole("EMPLOYEE")));
        viewer = addMember("viewer", List.of(companyRole("EMPLOYEE")));
        outsider = addMember("outsider", List.of(companyRole("EMPLOYEE")));
        assertThat(status(dev.client().post("/api/v1/projects", Map.of("code", "NOPE", "name", "x")))).isEqualTo(403);

        MvcResult p = pm.client().post("/api/v1/projects", Map.of("code", "WEB", "name", "Website mới", "status", "ACTIVE",
                "priority", "HIGH"));
        assertThat(status(p)).as(p.getResponse().getContentAsString()).isEqualTo(201);
        projectId = id(p);
        assertThat(body(p).get("myRole").asString()).isEqualTo("MANAGER");
        assertThat(status(pm.client().put("/api/v1/projects/" + projectId + "/members",
                Map.of("userId", dev.userId(), "role", "MEMBER")))).isEqualTo(200);
        assertThat(status(pm.client().put("/api/v1/projects/" + projectId + "/members",
                Map.of("userId", viewer.userId(), "role", "VIEWER")))).isEqualTo(200);
    }

    private JsonNode createTask(Client as, String title, List<UUID> assignees) throws Exception {
        MvcResult r = as.post("/api/v1/projects/" + projectId + "/tasks", Map.of("task", Map.of("title", title, "priority", "HIGH"),
                "assigneeIds", assignees));
        assertThat(status(r)).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return body(r);
    }

    private JsonNode transition(Client as, UUID taskId, String to, int expectedStatus) throws Exception {
        MvcResult r = as.post("/api/v1/tasks/" + taskId + "/transition", Map.of("status", to));
        assertThat(status(r)).as(r.getResponse().getContentAsString()).isEqualTo(expectedStatus);
        return body(r);
    }

    @Test
    void memberCreatesAndAssignsWorkManagerControlsCompletion() throws Exception {
        JsonNode t = createTask(dev.client(), "Thiết kế trang chủ", List.of(dev.userId()));
        UUID taskId = UUID.fromString(t.get("task").get("id").asString());
        assertThat(t.get("task").get("key").asString()).isEqualTo("WEB-1");
        assertThat(t.get("task").get("assignees").get(0).get("userId").asString()).isEqualTo(dev.userId().toString());
        assertThat(t.get("permissions").get("allowedStatuses").toString()).contains("IN_PROGRESS").doesNotContain("DONE");

        // viewer reads and comments but cannot create or change tasks; outsiders do not even see the project
        assertThat(status(viewer.client().post("/api/v1/projects/" + projectId + "/tasks",
                Map.of("task", Map.of("title", "x"))))).isEqualTo(403);
        assertThat(status(viewer.client().post("/api/v1/tasks/" + taskId + "/comments", Map.of("body", "Đẹp quá")))).isEqualTo(201);
        assertThat(status(viewer.client().post("/api/v1/tasks/" + taskId + "/transition", Map.of("status", "IN_PROGRESS"))))
                .isEqualTo(403);
        assertThat(status(outsider.client().get("/api/v1/projects/" + projectId))).isEqualTo(404);
        assertThat(status(outsider.client().get("/api/v1/tasks/" + taskId))).isEqualTo(404);
        assertThat(body(outsider.client().get("/api/v1/projects")).get("totalElements").asLong()).isZero();

        // cannot assign people outside the project
        MvcResult badAssignee = pm.client().put("/api/v1/tasks/" + taskId + "/assignees", Map.of("userIds", List.of(outsider.userId())));
        assertThat(code(badAssignee)).isEqualTo("ASSIGNEE_NOT_PROJECT_MEMBER");

        transition(dev.client(), taskId, "IN_PROGRESS", 200);
        transition(dev.client(), taskId, "IN_REVIEW", 200);
        JsonNode denied = transition(dev.client(), taskId, "DONE", 422);
        assertThat(denied.get("code").asString()).isEqualTo("TRANSITION_NOT_ALLOWED");
        JsonNode done = transition(pm.client(), taskId, "DONE", 200);
        assertThat(done.get("task").get("status").asString()).isEqualTo("DONE");
        assertThat(done.get("completedAt").isNull()).isFalse();

        JsonNode project = body(pm.client().get("/api/v1/projects/" + projectId));
        assertThat(project.get("taskTotal").asInt()).isEqualTo(1);
        assertThat(project.get("progress").asInt()).isEqualTo(100);

        JsonNode activity = body(dev.client().get("/api/v1/tasks/" + taskId + "/activity"));
        assertThat(activity.toString()).contains("created").contains("status_changed").contains("assignees_changed");
        JsonNode mine = body(dev.client().get("/api/v1/tasks?mine=true"));
        assertThat(mine.get("totalElements").asLong()).isEqualTo(1);
    }

    @Test
    void dependenciesSubtasksAndChecklistGuardCompletion() throws Exception {
        UUID a = UUID.fromString(createTask(pm.client(), "API", List.of()).get("task").get("id").asString());
        UUID b = UUID.fromString(createTask(pm.client(), "UI", List.of()).get("task").get("id").asString());
        assertThat(status(pm.client().post("/api/v1/tasks/" + b + "/dependencies", Map.of("dependsOnId", a)))).isEqualTo(200);
        MvcResult cycle = pm.client().post("/api/v1/tasks/" + a + "/dependencies", Map.of("dependsOnId", b));
        assertThat(code(cycle)).isEqualTo("DEPENDENCY_CYCLE");
        assertThat(transition(pm.client(), b, "DONE", 422).get("code").asString()).isEqualTo("TASK_BLOCKED");

        MvcResult sub = pm.client().post("/api/v1/projects/" + projectId + "/tasks", Map.of("task", Map.of("title", "Endpoint"),
                "parentId", a));
        assertThat(status(sub)).isEqualTo(201);
        UUID subId = UUID.fromString(body(sub).get("task").get("id").asString());
        assertThat(transition(pm.client(), a, "DONE", 422).get("code").asString()).isEqualTo("SUBTASKS_OPEN");
        MvcResult nested = pm.client().post("/api/v1/projects/" + projectId + "/tasks", Map.of("task", Map.of("title", "x"),
                "parentId", subId));
        assertThat(code(nested)).isEqualTo("SUBTASK_DEPTH");

        JsonNode withItem = body(pm.client().post("/api/v1/tasks/" + a + "/checklist", Map.of("content", "Viết test")));
        String itemId = withItem.get("checklist").get(0).get("id").asString();
        JsonNode checked = body(pm.client().patch("/api/v1/tasks/" + a + "/checklist/" + itemId, Map.of("done", true)));
        assertThat(checked.get("task").get("checklistDone").asInt()).isEqualTo(1);

        transition(pm.client(), subId, "DONE", 200);
        transition(pm.client(), a, "DONE", 200);
        transition(pm.client(), b, "DONE", 200);
        JsonNode detail = body(pm.client().get("/api/v1/tasks/" + a));
        assertThat(detail.get("subtasks").get(0).get("status").asString()).isEqualTo("DONE");
        assertThat(detail.get("blocks").get(0).get("id").asString()).isEqualTo(b.toString());
    }

    @Test
    void kanbanMoveReordersColumnsAndRespectsRoles() throws Exception {
        UUID t1 = UUID.fromString(createTask(dev.client(), "T1", List.of(dev.userId())).get("task").get("id").asString());
        UUID t2 = UUID.fromString(createTask(dev.client(), "T2", List.of(dev.userId())).get("task").get("id").asString());
        UUID t3 = UUID.fromString(createTask(pm.client(), "T3", List.of()).get("task").get("id").asString());

        MvcResult moved = dev.client().post("/api/v1/tasks/" + t2 + "/move", Map.of("status", "IN_PROGRESS", "index", 0));
        assertThat(status(moved)).as(moved.getResponse().getContentAsString()).isEqualTo(200);
        MvcResult moved2 = dev.client().post("/api/v1/tasks/" + t1 + "/move", Map.of("status", "IN_PROGRESS", "index", 0));
        JsonNode board = body(moved2);
        JsonNode inProgress = null;
        for (JsonNode c : board.get("columns")) if (c.get("status").asString().equals("IN_PROGRESS")) inProgress = c;
        assertThat(inProgress.get("tasks").get(0).get("id").asString()).isEqualTo(t1.toString());
        assertThat(inProgress.get("tasks").get(1).get("id").asString()).isEqualTo(t2.toString());

        // a member cannot move a task they neither created nor are assigned to
        MvcResult foreign = dev.client().post("/api/v1/tasks/" + t3 + "/move", Map.of("status", "IN_PROGRESS", "index", 0));
        assertThat(status(foreign)).isEqualTo(403);
        assertThat(code(foreign)).isEqualTo("NOT_TASK_PARTICIPANT");

        // completed projects are read-only; projects with tasks cannot be deleted
        long version = body(pm.client().get("/api/v1/projects/" + projectId)).get("version").asLong();
        assertThat(status(pm.client().put("/api/v1/projects/" + projectId, Map.of("code", "WEB", "name", "Website mới",
                "status", "COMPLETED", "version", version)))).isEqualTo(200);
        assertThat(code(dev.client().post("/api/v1/tasks/" + t1 + "/transition", Map.of("status", "IN_REVIEW"))))
                .isEqualTo("PROJECT_CLOSED");
        assertThat(code(owner.delete("/api/v1/projects/" + projectId))).isEqualTo("PROJECT_HAS_TASKS");
    }

    @Test
    void projectScopedRoleAndTenantIsolation() throws Exception {
        UUID taskId = UUID.fromString(createTask(pm.client(), "Scoped", List.of()).get("task").get("id").asString());
        // AUDITOR has company-wide project:read: sees but cannot change
        Member auditor = addMember("aud", List.of(companyRole("AUDITOR")));
        assertThat(status(auditor.client().get("/api/v1/tasks/" + taskId))).isEqualTo(200);
        assertThat(status(auditor.client().put("/api/v1/tasks/" + taskId, Map.of("title", "x")))).isEqualTo(403);
        // a project-scoped role assignment must reference a project of the company
        assertThat(code(owner.post("/api/v1/members", Map.of("email", unique("ps") + "@erp.test", "fullName", "P",
                "initialPassword", "Initial-passw0rd-1",
                "roles", List.of(scopedRole("PROJECT_MANAGER", "PROJECT", UUID.randomUUID())))))).isEqualTo("INVALID_SCOPE");

        Client otherOwner = loginNew("other-p", true);
        Client other = otherOwner.in(createCompany(otherOwner, "Công ty khác"));
        assertThat(status(other.get("/api/v1/projects/" + projectId))).isEqualTo(404);
        assertThat(status(other.get("/api/v1/tasks/" + taskId))).isEqualTo(404);
        assertThat(status(other.post("/api/v1/tasks/" + taskId + "/comments", Map.of("body", "x")))).isEqualTo(404);
        assertThat(body(other.get("/api/v1/tasks")).get("totalElements").asLong()).isZero();
        assertThat(body(dev.client().get("/api/v1/dashboard/summary")).get("work").get("myOpenTasks").asLong()).isZero();
    }
}
