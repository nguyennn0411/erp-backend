package com.company.erp.modules.projects.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.projects.application.ProjectService;
import com.company.erp.modules.projects.application.ProjectService.MemberView;
import com.company.erp.modules.projects.application.ProjectService.MilestoneView;
import com.company.erp.modules.projects.application.ProjectService.ProjectView;
import com.company.erp.modules.projects.domain.Milestone;
import com.company.erp.modules.projects.domain.Project;
import com.company.erp.modules.projects.domain.ProjectMember;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/projects")
@Tag(name = "Projects")
class ProjectController {

    private static final Map<String, String> SORTS = Map.of("code", "code", "name", "name", "status", "status",
            "dueDate", "dueDate", "createdAt", "createdAt", "priority", "priority");

    record ProjectRequest(@NotBlank @Pattern(regexp = "[A-Za-z][A-Za-z0-9]{1,19}") String code,
            @NotBlank @Size(max = 200) String name, @Size(max = 5000) String description, Project.Status status,
            Project.Priority priority, LocalDate startDate, LocalDate dueDate, UUID departmentId, UUID ownerUserId, Long version) {
        ProjectService.ProjectCommand toCommand() {
            return new ProjectService.ProjectCommand(code, name, description, status, priority, startDate, dueDate, departmentId,
                    ownerUserId, version);
        }
    }

    record MemberRequest(@NotNull UUID userId, @NotNull ProjectMember.Role role) {
    }

    record MilestoneRequest(@NotBlank @Size(max = 200) String name, @Size(max = 2000) String description,
            @NotNull LocalDate dueDate, Milestone.Status status, Long version) {
    }

    private final ProjectService service;

    ProjectController(ProjectService service) {
        this.service = service;
    }

    @GetMapping
    PageResponse<ProjectView> list(@RequestParam(required = false) String q, @RequestParam(required = false) Project.Status status,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return service.list(q, status, PageQuery.of(page, size, sort, SORTS, Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    @GetMapping("/{id}")
    ProjectView get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ProjectView create(@Valid @RequestBody ProjectRequest r) {
        return service.create(r.toCommand());
    }

    @PutMapping("/{id}")
    ProjectView update(@PathVariable UUID id, @Valid @RequestBody ProjectRequest r) {
        return service.update(id, r.toCommand());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    @GetMapping("/{id}/members")
    List<MemberView> members(@PathVariable UUID id) {
        return service.members(id);
    }

    @PutMapping("/{id}/members")
    List<MemberView> setMember(@PathVariable UUID id, @Valid @RequestBody MemberRequest r) {
        return service.setMember(id, r.userId(), r.role());
    }

    @DeleteMapping("/{id}/members/{userId}")
    List<MemberView> removeMember(@PathVariable UUID id, @PathVariable UUID userId) {
        return service.removeMember(id, userId);
    }

    @GetMapping("/{id}/milestones")
    List<MilestoneView> milestones(@PathVariable UUID id) {
        return service.milestones(id);
    }

    @PostMapping("/{id}/milestones")
    @ResponseStatus(HttpStatus.CREATED)
    MilestoneView createMilestone(@PathVariable UUID id, @Valid @RequestBody MilestoneRequest r) {
        return service.saveMilestone(id, null, r.name(), r.description(), r.dueDate(), r.status(), null);
    }

    @PutMapping("/{id}/milestones/{milestoneId}")
    MilestoneView updateMilestone(@PathVariable UUID id, @PathVariable UUID milestoneId, @Valid @RequestBody MilestoneRequest r) {
        return service.saveMilestone(id, milestoneId, r.name(), r.description(), r.dueDate(), r.status(), r.version());
    }

    @DeleteMapping("/{id}/milestones/{milestoneId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteMilestone(@PathVariable UUID id, @PathVariable UUID milestoneId) {
        service.deleteMilestone(id, milestoneId);
    }
}
