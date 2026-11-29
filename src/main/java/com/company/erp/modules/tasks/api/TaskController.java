package com.company.erp.modules.tasks.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.tasks.application.TaskService;
import com.company.erp.modules.tasks.application.TaskService.ActivityView;
import com.company.erp.modules.tasks.application.TaskService.Board;
import com.company.erp.modules.tasks.application.TaskService.CommentView;
import com.company.erp.modules.tasks.application.TaskService.TaskCard;
import com.company.erp.modules.tasks.application.TaskService.TaskDetail;
import com.company.erp.modules.tasks.domain.Task;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Tasks")
class TaskController {

    private static final Map<String, String> SORTS = Map.of("number", "number", "title", "title", "dueDate", "dueDate",
            "priority", "priority", "status", "status", "createdAt", "createdAt", "updatedAt", "updatedAt");

    record TaskRequest(@NotBlank @Size(max = 300) String title, @Size(max = 20000) String description, Task.Priority priority,
            LocalDate startDate, LocalDate dueDate, @DecimalMin("0") @DecimalMax("9999") BigDecimal estimateHours,
            Long version) {
        TaskService.TaskCommand toCommand() {
            return new TaskService.TaskCommand(title, description, priority, startDate, dueDate, estimateHours, version);
        }
    }

    record CreateTaskRequest(@NotNull @Valid TaskRequest task, UUID parentId, Task.Status status, List<UUID> assigneeIds) {
    }

    record TransitionRequest(@NotNull Task.Status status, Long version) {
    }

    record MoveRequest(@NotNull Task.Status status, @Min(0) Integer index, Long version) {
    }

    record AssigneesRequest(@NotNull List<UUID> userIds) {
    }

    record ChecklistRequest(@Size(max = 500) String content, Boolean done) {
    }

    record DependencyRequest(@NotNull UUID dependsOnId) {
    }

    record CommentRequest(@NotBlank @Size(max = 5000) String body) {
    }

    private final TaskService service;

    TaskController(TaskService service) {
        this.service = service;
    }

    @GetMapping("/projects/{projectId}/board")
    Board board(@PathVariable UUID projectId) {
        return service.board(projectId);
    }

    @PostMapping("/projects/{projectId}/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    TaskDetail create(@PathVariable UUID projectId, @Valid @RequestBody CreateTaskRequest r) {
        return service.create(projectId, r.parentId(), r.status(), r.task().toCommand(), r.assigneeIds());
    }

    @GetMapping("/tasks")
    PageResponse<TaskCard> search(@RequestParam(required = false) UUID projectId, @RequestParam(required = false) Task.Status status,
            @RequestParam(required = false) Task.Priority priority, @RequestParam(defaultValue = "false") boolean mine,
            @RequestParam(required = false) UUID assignee, @RequestParam(defaultValue = "false") boolean open,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueBefore,
            @RequestParam(defaultValue = "false") boolean topLevel, @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return service.search(new TaskService.Filter(projectId, status, priority, mine, assignee, open, dueBefore, topLevel, q),
                PageQuery.of(page, size, sort, SORTS, Sort.by(Sort.Direction.DESC, "updatedAt")));
    }

    @GetMapping("/tasks/{id}")
    TaskDetail get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PutMapping("/tasks/{id}")
    TaskDetail update(@PathVariable UUID id, @Valid @RequestBody TaskRequest r) {
        return service.update(id, r.toCommand());
    }

    @DeleteMapping("/tasks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    @PostMapping("/tasks/{id}/transition")
    TaskDetail transition(@PathVariable UUID id, @Valid @RequestBody TransitionRequest r) {
        return service.transition(id, r.status(), r.version());
    }

    @PostMapping("/tasks/{id}/move")
    Board move(@PathVariable UUID id, @Valid @RequestBody MoveRequest r) {
        return service.move(id, r.status(), r.index() == null ? 0 : r.index(), r.version());
    }

    @PutMapping("/tasks/{id}/assignees")
    TaskDetail assignees(@PathVariable UUID id, @Valid @RequestBody AssigneesRequest r) {
        return service.setAssignees(id, r.userIds());
    }

    @PostMapping("/tasks/{id}/checklist")
    TaskDetail addChecklist(@PathVariable UUID id, @Valid @RequestBody ChecklistRequest r) {
        if (r.content() == null || r.content().isBlank()) {
            throw com.company.erp.shared.exceptions.ErpException.badRequest("CONTENT_REQUIRED", "Checklist item text is required");
        }
        return service.addChecklistItem(id, r.content());
    }

    @PatchMapping("/tasks/{id}/checklist/{itemId}")
    TaskDetail updateChecklist(@PathVariable UUID id, @PathVariable UUID itemId, @Valid @RequestBody ChecklistRequest r) {
        return service.updateChecklistItem(id, itemId, r.content(), r.done());
    }

    @DeleteMapping("/tasks/{id}/checklist/{itemId}")
    TaskDetail deleteChecklist(@PathVariable UUID id, @PathVariable UUID itemId) {
        return service.deleteChecklistItem(id, itemId);
    }

    @PostMapping("/tasks/{id}/dependencies")
    TaskDetail addDependency(@PathVariable UUID id, @Valid @RequestBody DependencyRequest r) {
        return service.addDependency(id, r.dependsOnId());
    }

    @DeleteMapping("/tasks/{id}/dependencies/{dependsOnId}")
    TaskDetail removeDependency(@PathVariable UUID id, @PathVariable UUID dependsOnId) {
        return service.removeDependency(id, dependsOnId);
    }

    @GetMapping("/tasks/{id}/comments")
    List<CommentView> comments(@PathVariable UUID id) {
        return service.comments(id);
    }

    @PostMapping("/tasks/{id}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    List<CommentView> addComment(@PathVariable UUID id, @Valid @RequestBody CommentRequest r) {
        return service.addComment(id, r.body());
    }

    @PutMapping("/tasks/{id}/comments/{commentId}")
    List<CommentView> editComment(@PathVariable UUID id, @PathVariable UUID commentId, @Valid @RequestBody CommentRequest r) {
        return service.editComment(id, commentId, r.body());
    }

    @DeleteMapping("/tasks/{id}/comments/{commentId}")
    List<CommentView> deleteComment(@PathVariable UUID id, @PathVariable UUID commentId) {
        return service.deleteComment(id, commentId);
    }

    @GetMapping("/tasks/{id}/activity")
    List<ActivityView> activity(@PathVariable UUID id) {
        return service.activity(id);
    }
}
