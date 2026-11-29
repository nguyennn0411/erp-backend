package com.company.erp.modules.tasks.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.access.MemberDirectory;
import com.company.erp.modules.projects.ProjectDirectory;
import com.company.erp.modules.projects.ProjectDirectory.ProjectInfo;
import com.company.erp.modules.projects.ProjectDirectory.ProjectRole;
import com.company.erp.modules.tasks.domain.ChecklistItem;
import com.company.erp.modules.tasks.domain.Task;
import com.company.erp.modules.tasks.domain.TaskActivity;
import com.company.erp.modules.tasks.domain.TaskAssignment;
import com.company.erp.modules.tasks.domain.TaskComment;
import com.company.erp.modules.tasks.domain.TaskDependency;
import com.company.erp.modules.tasks.repository.ChecklistItemRepository;
import com.company.erp.modules.tasks.repository.TaskActivityRepository;
import com.company.erp.modules.tasks.repository.TaskAssignmentRepository;
import com.company.erp.modules.tasks.repository.TaskCommentRepository;
import com.company.erp.modules.tasks.repository.TaskDependencyRepository;
import com.company.erp.modules.tasks.repository.TaskRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.PermissionDeniedException;

import tools.jackson.databind.json.JsonMapper;

/**
 * Tasks inside projects. Authorization is the effective project role (see {@link ProjectDirectory}):
 * VIEWER reads and comments, MEMBER creates tasks and works on tasks they are assigned to or created,
 * MANAGER controls everything including completing reviewed work, cancelling and reopening.
 */
@Service
public class TaskService implements com.company.erp.modules.tasks.TaskStatistics {

    private static final UUID NONE = new UUID(0, 0);

    public record Person(UUID userId, String fullName) {
    }

    public record TaskCard(UUID id, UUID projectId, String key, int number, UUID parentId, String title, String status,
            String priority, LocalDate startDate, LocalDate dueDate, boolean overdue, List<Person> assignees, int subtaskCount,
            int subtaskDone, int checklistTotal, int checklistDone, int position, long version) {
    }

    public record TaskRef(UUID id, String key, String title, String status) {
    }

    public record ChecklistView(UUID id, String content, boolean done, int position, long version) {
    }

    public record Permissions(boolean canEdit, boolean canDelete, boolean canComment, boolean canAssign,
            List<String> allowedStatuses) {
    }

    public record TaskDetail(TaskCard task, String description, java.math.BigDecimal estimateHours, Person createdBy,
            Instant completedAt, Instant createdAt, Instant updatedAt, String projectName, String myRole,
            List<ChecklistView> checklist, List<TaskCard> subtasks, List<TaskRef> dependsOn, List<TaskRef> blocks,
            TaskRef parent, Permissions permissions) {
    }

    public record Column(String status, List<TaskCard> tasks) {
    }

    public record Board(UUID projectId, String projectCode, String projectName, String myRole, boolean closed,
            List<Column> columns) {
    }

    public record CommentView(UUID id, Person author, String body, boolean edited, boolean mine, Instant createdAt,
            Instant updatedAt) {
    }

    public record ActivityView(UUID id, Person actor, String type, String details, Instant createdAt) {
    }

    public record TaskCommand(String title, String description, Task.Priority priority, LocalDate startDate, LocalDate dueDate,
            BigDecimal estimateHours, Long version) {
    }

    public record Filter(UUID projectId, Task.Status status, Task.Priority priority, boolean mine, UUID assignee,
            boolean openOnly, LocalDate dueBefore, boolean topLevel, String q) {
    }

    private final TaskRepository tasks;
    private final TaskAssignmentRepository assignments;
    private final ChecklistItemRepository checklist;
    private final TaskCommentRepository comments;
    private final TaskDependencyRepository dependencies;
    private final TaskActivityRepository activities;
    private final ProjectDirectory projects;
    private final MemberDirectory members;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final JsonMapper json;
    private final Clock clock;

    public TaskService(TaskRepository tasks, TaskAssignmentRepository assignments, ChecklistItemRepository checklist,
            TaskCommentRepository comments, TaskDependencyRepository dependencies, TaskActivityRepository activities,
            ProjectDirectory projects, MemberDirectory members, AccessControl access, AuditPublisher audit, JsonMapper json,
            Clock clock) {
        this.tasks = tasks;
        this.assignments = assignments;
        this.checklist = checklist;
        this.comments = comments;
        this.dependencies = dependencies;
        this.activities = activities;
        this.projects = projects;
        this.members = members;
        this.access = access;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- queries

    @Transactional(readOnly = true)
    public Board board(UUID projectId) {
        ProjectInfo p = projects.require(projectId, ProjectRole.VIEWER);
        List<Task> list = tasks.board(access.requireCompanyId(), projectId);
        List<TaskCard> cards = cards(list);
        Map<Task.Status, List<TaskCard>> byStatus = new EnumMap<>(Task.Status.class);
        for (Task.Status s : Task.Status.values()) byStatus.put(s, new ArrayList<>());
        cards.forEach(c -> byStatus.get(Task.Status.valueOf(c.status())).add(c));
        List<Column> columns = byStatus.entrySet().stream().map(e -> new Column(e.getKey().name(), e.getValue())).toList();
        return new Board(p.id(), p.code(), p.name(), p.role().name(), p.closed(), columns);
    }

    @Transactional(readOnly = true)
    public PageResponse<TaskCard> search(Filter f, Pageable pageable) {
        UUID companyId = access.requireCompanyId();
        boolean restrict;
        Collection<UUID> projectIds;
        if (f.projectId() != null) {
            projects.require(f.projectId(), ProjectRole.VIEWER);
            restrict = false;
            projectIds = Set.of(NONE);
        } else {
            Set<UUID> visible = projects.visibleProjectIds();
            restrict = visible != null;
            projectIds = visible == null || visible.isEmpty() ? Set.of(NONE) : visible;
        }
        UUID assignee = f.mine() ? CurrentUser.id() : f.assignee();
        String q = f.q() == null || f.q().isBlank() ? null : f.q().trim();
        var page = tasks.search(companyId, restrict, projectIds, f.projectId(), f.status(), f.priority(), f.openOnly(),
                f.dueBefore() != null, f.dueBefore() == null ? LocalDate.of(9999, 12, 31) : f.dueBefore(), assignee, f.topLevel(), q, pageable);
        List<TaskCard> cards = cards(page.getContent());
        return new PageResponse<>(cards, page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }

    @Transactional(readOnly = true)
    public TaskDetail get(UUID id) {
        Task t = load(id);
        ProjectInfo p = projects.require(t.getProjectId(), ProjectRole.VIEWER);
        return detail(t, p);
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public TaskDetail create(UUID projectId, UUID parentId, Task.Status status, TaskCommand cmd, List<UUID> assigneeIds) {
        ProjectInfo p = projects.require(projectId, ProjectRole.MEMBER);
        requireOpen(p);
        UUID companyId = access.requireCompanyId();
        if (parentId != null) {
            Task parent = load(parentId);
            if (!parent.getProjectId().equals(projectId)) {
                throw ErpException.badRequest("INVALID_PARENT", "The parent task belongs to another project");
            }
            if (parent.getParentId() != null) {
                throw ErpException.unprocessable("SUBTASK_DEPTH", "Subtasks cannot have their own subtasks");
            }
        }
        Task.Status initial = status == null ? Task.Status.TODO : status;
        if (initial == Task.Status.DONE || initial == Task.Status.CANCELLED) {
            throw ErpException.badRequest("INVALID_STATUS", "New tasks must start open");
        }
        validateDates(cmd);
        Task t = new Task(companyId, projectId, parentId, projects.nextTaskNumber(projectId), CurrentUser.id());
        t.update(cmd.title(), cmd.description(), cmd.priority(), cmd.startDate(), cmd.dueDate(), cmd.estimateHours());
        t.moveTo(initial, clock.instant());
        t.setPosition(parentId == null ? tasks.maxPosition(projectId, initial) + 1 : 0);
        tasks.saveAndFlush(t);
        log(t, "created", Map.of("title", t.getTitle(), "status", initial.name()));
        if (assigneeIds != null && !assigneeIds.isEmpty()) {
            replaceAssignees(t, assigneeIds);
        }
        refreshCounts(projectId);
        audit.record("task.created", "task", t.getId(), "Created task " + p.code() + "-" + t.getNumber(),
                Map.of("projectId", projectId.toString()));
        return detail(t, p);
    }

    @Transactional
    public TaskDetail update(UUID id, TaskCommand cmd) {
        Task t = load(id);
        ProjectInfo p = projects.require(t.getProjectId(), ProjectRole.MEMBER);
        requireOpen(p);
        requireWork(t, p);
        checkVersion(t, cmd.version());
        validateDates(cmd);
        Map<String, Object> changes = new HashMap<>();
        if (!Objects.equals(t.getTitle(), cmd.title() == null ? null : cmd.title().trim())) changes.put("title", cmd.title().trim());
        if (cmd.priority() != null && cmd.priority() != t.getPriority()) changes.put("priority", cmd.priority().name());
        if (!Objects.equals(t.getDueDate(), cmd.dueDate())) changes.put("dueDate", String.valueOf(cmd.dueDate()));
        t.update(cmd.title(), cmd.description(), cmd.priority(), cmd.startDate(), cmd.dueDate(), cmd.estimateHours());
        tasks.saveAndFlush(t);
        if (!changes.isEmpty()) log(t, "updated", changes);
        return detail(t, p);
    }

    @Transactional
    public TaskDetail transition(UUID id, Task.Status to, Long version) {
        Task t = load(id);
        ProjectInfo p = projects.require(t.getProjectId(), ProjectRole.MEMBER);
        requireOpen(p);
        if (version != null) checkVersion(t, version);
        applyTransition(t, p, to);
        tasks.saveAndFlush(t);
        refreshCounts(t.getProjectId());
        return detail(t, p);
    }

    /** Kanban drag & drop: optional status change plus position within the target column (0-based). */
    @Transactional
    public Board move(UUID id, Task.Status to, int index, Long version) {
        Task t = load(id);
        ProjectInfo p = projects.require(t.getProjectId(), ProjectRole.MEMBER);
        requireOpen(p);
        if (t.getParentId() != null) {
            throw ErpException.unprocessable("SUBTASK_NOT_ON_BOARD", "Subtasks are managed inside their parent task");
        }
        if (version != null) checkVersion(t, version);
        if (to != t.getStatus()) {
            applyTransition(t, p, to);
        } else {
            requireWork(t, p);
        }
        List<Task> column = new ArrayList<>(tasks.column(t.getCompanyId(), t.getProjectId(), to));
        column.removeIf(x -> x.getId().equals(t.getId()));
        int at = Math.max(0, Math.min(index, column.size()));
        column.add(at, t);
        for (int i = 0; i < column.size(); i++) {
            if (column.get(i).getPosition() != i || column.get(i) == t) column.get(i).setPosition(i);
        }
        tasks.saveAll(column);
        tasks.flush();
        refreshCounts(t.getProjectId());
        return board(t.getProjectId());
    }

    @Transactional
    public TaskDetail setAssignees(UUID id, List<UUID> userIds) {
        Task t = load(id);
        ProjectInfo p = projects.require(t.getProjectId(), ProjectRole.MEMBER);
        requireOpen(p);
        if (p.role() != ProjectRole.MANAGER && !CurrentUser.id().equals(t.getCreatedBy())) {
            throw new PermissionDeniedException("project:update");
        }
        replaceAssignees(t, userIds == null ? List.of() : userIds);
        return detail(t, p);
    }

    @Transactional
    public void delete(UUID id) {
        Task t = load(id);
        ProjectInfo p = projects.require(t.getProjectId(), ProjectRole.MEMBER);
        requireOpen(p);
        boolean creatorDraft = CurrentUser.id().equals(t.getCreatedBy()) && t.getStatus() == Task.Status.TODO;
        if (p.role() != ProjectRole.MANAGER && !creatorDraft) {
            throw new PermissionDeniedException("project:update");
        }
        tasks.delete(t);
        tasks.flush();
        refreshCounts(t.getProjectId());
        audit.record("task.deleted", "task", t.getId(), "Deleted task " + p.code() + "-" + t.getNumber(),
                Map.of("projectId", t.getProjectId().toString(), "title", t.getTitle()));
    }

    // ---------------------------------------------------------------- checklist

    @Transactional
    public TaskDetail addChecklistItem(UUID taskId, String content) {
        Task t = load(taskId);
        ProjectInfo p = workOn(t);
        checklist.save(new ChecklistItem(t.getCompanyId(), t.getId(), content, checklist.maxPosition(t.getId()) + 1));
        log(t, "checklist_added", Map.of("content", content.trim()));
        return detail(t, p);
    }

    @Transactional
    public TaskDetail updateChecklistItem(UUID taskId, UUID itemId, String content, Boolean done) {
        Task t = load(taskId);
        ProjectInfo p = workOn(t);
        ChecklistItem item = checklist.findByIdAndCompanyIdAndTaskId(itemId, t.getCompanyId(), t.getId())
                .orElseThrow(() -> ErpException.notFound("checklist_item"));
        boolean wasDone = item.isDone();
        item.update(content, done);
        checklist.saveAndFlush(item);
        if (done != null && done != wasDone) log(t, done ? "checklist_checked" : "checklist_unchecked", Map.of("content", item.getContent()));
        return detail(t, p);
    }

    @Transactional
    public TaskDetail deleteChecklistItem(UUID taskId, UUID itemId) {
        Task t = load(taskId);
        ProjectInfo p = workOn(t);
        ChecklistItem item = checklist.findByIdAndCompanyIdAndTaskId(itemId, t.getCompanyId(), t.getId())
                .orElseThrow(() -> ErpException.notFound("checklist_item"));
        checklist.delete(item);
        log(t, "checklist_removed", Map.of("content", item.getContent()));
        return detail(t, p);
    }

    // ---------------------------------------------------------------- dependencies

    @Transactional
    public TaskDetail addDependency(UUID taskId, UUID dependsOnId) {
        Task t = load(taskId);
        ProjectInfo p = workOn(t);
        Task other = load(dependsOnId);
        if (!other.getProjectId().equals(t.getProjectId())) {
            throw ErpException.badRequest("INVALID_DEPENDENCY", "Dependencies must be within the same project");
        }
        if (other.getId().equals(t.getId())) {
            throw ErpException.unprocessable("DEPENDENCY_CYCLE", "A task cannot depend on itself");
        }
        if (dependencies.existsById(new TaskDependency.Key(t.getId(), other.getId()))) {
            return detail(t, p);
        }
        // adding t -> other creates a cycle if other already (transitively) depends on t
        Map<UUID, List<UUID>> edges = new HashMap<>();
        dependencies.inProject(t.getProjectId()).forEach(d -> edges.computeIfAbsent(d.getTaskId(), k -> new ArrayList<>()).add(d.getDependsOnId()));
        Deque<UUID> todo = new ArrayDeque<>(List.of(other.getId()));
        Set<UUID> seen = new HashSet<>();
        while (!todo.isEmpty()) {
            UUID cur = todo.pop();
            if (cur.equals(t.getId())) {
                throw ErpException.unprocessable("DEPENDENCY_CYCLE", "This dependency would create a cycle");
            }
            if (seen.add(cur)) todo.addAll(edges.getOrDefault(cur, List.of()));
        }
        dependencies.save(new TaskDependency(t.getCompanyId(), t.getId(), other.getId(), clock.instant()));
        log(t, "dependency_added", Map.of("dependsOn", p.code() + "-" + other.getNumber()));
        return detail(t, p);
    }

    @Transactional
    public TaskDetail removeDependency(UUID taskId, UUID dependsOnId) {
        Task t = load(taskId);
        ProjectInfo p = workOn(t);
        dependencies.findById(new TaskDependency.Key(t.getId(), dependsOnId)).ifPresent(d -> {
            dependencies.delete(d);
            log(t, "dependency_removed", Map.of("dependsOnId", dependsOnId.toString()));
        });
        return detail(t, p);
    }

    // ---------------------------------------------------------------- comments & activity

    @Transactional(readOnly = true)
    public List<CommentView> comments(UUID taskId) {
        Task t = load(taskId);
        projects.require(t.getProjectId(), ProjectRole.VIEWER);
        List<TaskComment> list = comments.findByCompanyIdAndTaskIdOrderByCreatedAtAsc(t.getCompanyId(), t.getId());
        Map<UUID, String> names = names(list.stream().map(TaskComment::getAuthorId).toList());
        UUID me = CurrentUser.id();
        return list.stream().map(c -> new CommentView(c.getId(), person(c.getAuthorId(), names), c.getBody(), c.isEdited(),
                me.equals(c.getAuthorId()), c.getCreatedAt(), c.getUpdatedAt())).toList();
    }

    @Transactional
    public List<CommentView> addComment(UUID taskId, String body) {
        Task t = load(taskId);
        ProjectInfo p = projects.require(t.getProjectId(), ProjectRole.VIEWER);
        requireOpen(p);
        comments.save(new TaskComment(t.getCompanyId(), t.getId(), CurrentUser.id(), body));
        log(t, "commented", Map.of());
        return comments(taskId);
    }

    @Transactional
    public List<CommentView> editComment(UUID taskId, UUID commentId, String body) {
        Task t = load(taskId);
        ProjectInfo p = projects.require(t.getProjectId(), ProjectRole.VIEWER);
        requireOpen(p);
        TaskComment c = comments.findByIdAndCompanyIdAndTaskId(commentId, t.getCompanyId(), t.getId())
                .orElseThrow(() -> ErpException.notFound("comment"));
        if (!CurrentUser.id().equals(c.getAuthorId())) {
            throw ErpException.forbidden("NOT_COMMENT_AUTHOR", "Only the author can edit a comment");
        }
        c.edit(body);
        comments.saveAndFlush(c);
        return comments(taskId);
    }

    @Transactional
    public List<CommentView> deleteComment(UUID taskId, UUID commentId) {
        Task t = load(taskId);
        ProjectInfo p = projects.require(t.getProjectId(), ProjectRole.VIEWER);
        TaskComment c = comments.findByIdAndCompanyIdAndTaskId(commentId, t.getCompanyId(), t.getId())
                .orElseThrow(() -> ErpException.notFound("comment"));
        if (!CurrentUser.id().equals(c.getAuthorId()) && p.role() != ProjectRole.MANAGER) {
            throw ErpException.forbidden("NOT_COMMENT_AUTHOR", "Only the author or a project manager can delete a comment");
        }
        comments.delete(c);
        log(t, "comment_deleted", Map.of());
        return comments(taskId);
    }

    @Transactional(readOnly = true)
    public List<ActivityView> activity(UUID taskId) {
        Task t = load(taskId);
        projects.require(t.getProjectId(), ProjectRole.VIEWER);
        List<TaskActivity> list = activities.findByCompanyIdAndTaskIdOrderByCreatedAtDesc(t.getCompanyId(), t.getId());
        Map<UUID, String> names = names(list.stream().map(TaskActivity::getActorId).toList());
        return list.stream().map(a -> new ActivityView(a.getId(), person(a.getActorId(), names), a.getType(), a.getDetails(),
                a.getCreatedAt())).toList();
    }

    // ---------------------------------------------------------------- stats (dashboard)

    @Override
    @Transactional(readOnly = true)
    public long myOpenTasks(UUID companyId) {
        return tasks.countOpenAssigned(companyId, CurrentUser.id());
    }

    @Override
    @Transactional(readOnly = true)
    public long myOverdueTasks(UUID companyId, LocalDate today) {
        return tasks.countOverdueAssigned(companyId, CurrentUser.id(), today);
    }

    // ---------------------------------------------------------------- internals

    private void applyTransition(Task t, ProjectInfo p, Task.Status to) {
        Task.Status from = t.getStatus();
        if (from == to) return;
        boolean manager = p.role() == ProjectRole.MANAGER;
        if (!manager) requireWork(t, p);
        if (!Task.allowed(from, to, manager)) {
            throw new ErpException(org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT, "TRANSITION_NOT_ALLOWED",
                    "Moving a task from " + from + " to " + to + " is not allowed for your project role",
                    Map.of("from", from.name(), "to", to.name(), "role", p.role().name()));
        }
        if (to == Task.Status.DONE) {
            Set<UUID> blockers = dependencies.findByTaskId(t.getId()).stream().map(TaskDependency::getDependsOnId).collect(Collectors.toSet());
            boolean blocked = !blockers.isEmpty() && tasks.findByCompanyIdAndIdIn(t.getCompanyId(), blockers).stream().anyMatch(Task::isOpen);
            if (blocked) {
                throw ErpException.unprocessable("TASK_BLOCKED", "Finish the tasks this task depends on first");
            }
            boolean openSubtasks = tasks.findByCompanyIdAndParentIdOrderByNumberAsc(t.getCompanyId(), t.getId()).stream().anyMatch(Task::isOpen);
            if (openSubtasks) {
                throw ErpException.unprocessable("SUBTASKS_OPEN", "Finish or cancel the subtasks first");
            }
        }
        t.moveTo(to, clock.instant());
        if (t.getParentId() == null) t.setPosition(tasks.maxPosition(t.getProjectId(), to) + 1);
        log(t, "status_changed", Map.of("from", from.name(), "to", to.name()));
    }

    private void replaceAssignees(Task t, List<UUID> userIds) {
        Set<UUID> wanted = new LinkedHashSet<>(userIds);
        if (wanted.size() > 20) throw ErpException.badRequest("TOO_MANY_ASSIGNEES", "A task can have at most 20 assignees");
        for (UUID u : wanted) {
            if (!projects.isMember(t.getProjectId(), u) || !members.isActiveMember(t.getCompanyId(), u)) {
                throw ErpException.badRequest("ASSIGNEE_NOT_PROJECT_MEMBER", "Assignees must be active members of the project");
            }
        }
        Set<UUID> before = assignments.findByCompanyIdAndTaskId(t.getCompanyId(), t.getId()).stream()
                .map(TaskAssignment::getUserId).collect(Collectors.toSet());
        if (before.equals(wanted)) return;
        assignments.deleteForTask(t.getCompanyId(), t.getId());
        Instant now = clock.instant();
        assignments.saveAll(wanted.stream().map(u -> new TaskAssignment(t.getCompanyId(), t.getId(), u, CurrentUser.id(), now)).toList());
        assignments.flush();
        Map<UUID, String> names = names(wanted);
        log(t, "assignees_changed", Map.of("assignees", wanted.stream().map(u -> names.getOrDefault(u, u.toString())).toList()));
    }

    private ProjectInfo workOn(Task t) {
        ProjectInfo p = projects.require(t.getProjectId(), ProjectRole.MEMBER);
        requireOpen(p);
        requireWork(t, p);
        return p;
    }

    /** Managers, or members who created the task or are assigned to it. */
    private void requireWork(Task t, ProjectInfo p) {
        if (!canWork(t, p)) {
            throw ErpException.forbidden("NOT_TASK_PARTICIPANT", "Only assignees, the creator or a project manager can change this task");
        }
    }

    private boolean canWork(Task t, ProjectInfo p) {
        if (p.role() == ProjectRole.MANAGER) return true;
        if (p.role() != ProjectRole.MEMBER) return false;
        UUID me = CurrentUser.id();
        return me.equals(t.getCreatedBy()) || assignments.existsById(new TaskAssignment.Key(t.getId(), me));
    }

    private static void requireOpen(ProjectInfo p) {
        if (p.closed()) {
            throw ErpException.unprocessable("PROJECT_CLOSED", "The project is completed or cancelled; reopen it to change tasks");
        }
    }

    private static void validateDates(TaskCommand cmd) {
        if (cmd.startDate() != null && cmd.dueDate() != null && cmd.dueDate().isBefore(cmd.startDate())) {
            throw ErpException.badRequest("INVALID_DATES", "Due date must not be before start date");
        }
    }

    private void refreshCounts(UUID projectId) {
        UUID companyId = access.requireCompanyId();
        projects.updateTaskCounts(projectId, tasks.countInProject(companyId, projectId), tasks.countDoneInProject(companyId, projectId));
    }

    private void log(Task t, String type, Map<String, Object> details) {
        activities.save(new TaskActivity(t.getCompanyId(), t.getId(), CurrentUser.id(), type, json.writeValueAsString(details),
                clock.instant()));
    }

    private void checkVersion(Task t, Long version) {
        if (version == null || version.longValue() != t.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The task was modified by someone else. Reload and try again.");
        }
    }

    private Task load(UUID id) {
        return tasks.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("task"));
    }

    private Map<UUID, String> names(Collection<UUID> userIds) {
        Set<UUID> ids = userIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, String> out = new HashMap<>();
        members.find(access.requireCompanyId(), ids).forEach((k, v) -> out.put(k, v.fullName()));
        return out;
    }

    private static Person person(UUID id, Map<UUID, String> names) {
        return id == null ? null : new Person(id, names.get(id));
    }

    private List<TaskCard> cards(List<Task> list) {
        if (list.isEmpty()) return List.of();
        UUID companyId = access.requireCompanyId();
        List<UUID> ids = list.stream().map(Task::getId).toList();
        Map<UUID, List<UUID>> assigned = new HashMap<>();
        assignments.findByCompanyIdAndTaskIdIn(companyId, ids)
                .forEach(a -> assigned.computeIfAbsent(a.getTaskId(), k -> new ArrayList<>()).add(a.getUserId()));
        Map<UUID, String> names = names(assigned.values().stream().flatMap(List::stream).toList());
        Map<UUID, int[]> subs = new HashMap<>();
        tasks.findByCompanyIdAndParentIdIn(companyId, ids).forEach(s -> {
            int[] c = subs.computeIfAbsent(s.getParentId(), k -> new int[2]);
            c[0]++;
            if (s.getStatus() == Task.Status.DONE) c[1]++;
        });
        Map<UUID, int[]> checks = new HashMap<>();
        checklist.findByCompanyIdAndTaskIdIn(companyId, ids).forEach(i -> {
            int[] c = checks.computeIfAbsent(i.getTaskId(), k -> new int[2]);
            c[0]++;
            if (i.isDone()) c[1]++;
        });
        Map<UUID, ProjectInfo> projectIdx = projects.find(list.stream().map(Task::getProjectId).collect(Collectors.toSet()));
        LocalDate today = LocalDate.now(clock);
        return list.stream().map(t -> {
            ProjectInfo p = projectIdx.get(t.getProjectId());
            int[] s = subs.getOrDefault(t.getId(), new int[2]);
            int[] c = checks.getOrDefault(t.getId(), new int[2]);
            List<Person> people = assigned.getOrDefault(t.getId(), List.of()).stream().map(u -> new Person(u, names.get(u))).toList();
            return new TaskCard(t.getId(), t.getProjectId(), (p == null ? "?" : p.code()) + "-" + t.getNumber(), t.getNumber(),
                    t.getParentId(), t.getTitle(), t.getStatus().name(), t.getPriority().name(), t.getStartDate(), t.getDueDate(),
                    t.isOpen() && t.getDueDate() != null && t.getDueDate().isBefore(today), people, s[0], s[1], c[0], c[1],
                    t.getPosition(), t.getVersion() == null ? 0 : t.getVersion());
        }).toList();
    }

    private TaskDetail detail(Task t, ProjectInfo p) {
        TaskCard card = cards(List.of(t)).get(0);
        List<ChecklistView> items = checklist.findByCompanyIdAndTaskIdOrderByPositionAsc(t.getCompanyId(), t.getId()).stream()
                .map(i -> new ChecklistView(i.getId(), i.getContent(), i.isDone(), i.getPosition(), i.getVersion() == null ? 0 : i.getVersion()))
                .toList();
        List<TaskCard> subtasks = cards(tasks.findByCompanyIdAndParentIdOrderByNumberAsc(t.getCompanyId(), t.getId()));
        Set<UUID> dependsOnIds = dependencies.findByTaskId(t.getId()).stream().map(TaskDependency::getDependsOnId).collect(Collectors.toSet());
        Set<UUID> blocksIds = dependencies.findByDependsOnId(t.getId()).stream().map(TaskDependency::getTaskId).collect(Collectors.toSet());
        Set<UUID> refIds = new HashSet<>(dependsOnIds);
        refIds.addAll(blocksIds);
        if (t.getParentId() != null) refIds.add(t.getParentId());
        Map<UUID, Task> refs = refIds.isEmpty() ? Map.of()
                : tasks.findByCompanyIdAndIdIn(t.getCompanyId(), refIds).stream().collect(Collectors.toMap(Task::getId, x -> x));
        java.util.function.Function<UUID, TaskRef> ref = id -> {
            Task r = refs.get(id);
            return r == null ? null : new TaskRef(r.getId(), p.code() + "-" + r.getNumber(), r.getTitle(), r.getStatus().name());
        };
        boolean manager = p.role() == ProjectRole.MANAGER;
        boolean work = !p.closed() && canWork(t, p);
        List<String> allowed = p.closed() || !(manager || work) ? List.of()
                : java.util.Arrays.stream(Task.Status.values()).filter(s -> s != t.getStatus() && Task.allowed(t.getStatus(), s, manager))
                        .map(Enum::name).toList();
        boolean canDelete = !p.closed() && (manager || (CurrentUser.id().equals(t.getCreatedBy()) && t.getStatus() == Task.Status.TODO));
        Permissions perms = new Permissions(work, canDelete, !p.closed(), !p.closed() && (manager || CurrentUser.id().equals(t.getCreatedBy())),
                allowed);
        Map<UUID, String> creator = names(t.getCreatedBy() == null ? List.of() : List.of(t.getCreatedBy()));
        return new TaskDetail(card, t.getDescription(), t.getEstimateHours(), person(t.getCreatedBy(), creator), t.getCompletedAt(),
                t.getCreatedAt(), t.getUpdatedAt(), p.name(), p.role().name(), items, subtasks,
                dependsOnIds.stream().map(ref).filter(Objects::nonNull).toList(),
                blocksIds.stream().map(ref).filter(Objects::nonNull).toList(),
                t.getParentId() == null ? null : ref.apply(t.getParentId()), perms);
    }
}
