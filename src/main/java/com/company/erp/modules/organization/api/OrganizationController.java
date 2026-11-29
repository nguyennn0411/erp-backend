package com.company.erp.modules.organization.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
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

import com.company.erp.modules.organization.application.DepartmentService;
import com.company.erp.modules.organization.application.DepartmentService.DepartmentView;
import com.company.erp.modules.organization.application.PositionService;
import com.company.erp.modules.organization.application.PositionService.PositionView;
import com.company.erp.modules.organization.domain.Department;
import com.company.erp.modules.organization.domain.Position;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Organization: departments, positions")
class OrganizationController {

    private static final Map<String, String> SORTS = Map.of("code", "code", "name", "name", "status", "status",
            "createdAt", "createdAt");
    private static final Map<String, String> POSITION_SORTS = Map.of("code", "code", "name", "name", "level", "level",
            "status", "status");

    record DepartmentRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,50}") String code,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 1000) String description,
            UUID parentId, UUID branchId, UUID managerUserId,
            Department.Status status, Long version) {
        DepartmentService.DepartmentCommand toCommand() {
            return new DepartmentService.DepartmentCommand(code, name, description, parentId, branchId, managerUserId, status, version);
        }
    }

    record PositionRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,50}") String code,
            @NotBlank @Size(max = 200) String name,
            UUID departmentId,
            @Min(1) @Max(20) Short level,
            @Size(max = 1000) String description,
            Position.Status status, Long version) {
        PositionService.PositionCommand toCommand() {
            return new PositionService.PositionCommand(code, name, departmentId, level, description, status, version);
        }
    }

    private final DepartmentService departments;
    private final PositionService positions;

    OrganizationController(DepartmentService departments, PositionService positions) {
        this.departments = departments;
        this.positions = positions;
    }

    @GetMapping("/departments")
    PageResponse<DepartmentView> listDepartments(@RequestParam(required = false) String q,
            @RequestParam(required = false) Department.Status status, @RequestParam(required = false) UUID parentId,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return departments.list(q, status, parentId, PageQuery.of(page, size, sort, SORTS, Sort.by("name")));
    }

    @GetMapping("/departments/all")
    List<DepartmentView> allDepartments() {
        return departments.all();
    }

    @GetMapping("/departments/{id}")
    DepartmentView getDepartment(@PathVariable UUID id) {
        return departments.get(id);
    }

    @PostMapping("/departments")
    @ResponseStatus(HttpStatus.CREATED)
    DepartmentView createDepartment(@Valid @RequestBody DepartmentRequest r) {
        return departments.create(r.toCommand());
    }

    @PutMapping("/departments/{id}")
    DepartmentView updateDepartment(@PathVariable UUID id, @Valid @RequestBody DepartmentRequest r) {
        return departments.update(id, r.toCommand());
    }

    @DeleteMapping("/departments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteDepartment(@PathVariable UUID id) {
        departments.delete(id);
    }

    @GetMapping("/positions")
    PageResponse<PositionView> listPositions(@RequestParam(required = false) String q,
            @RequestParam(required = false) Position.Status status, @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return positions.list(q, status, departmentId, PageQuery.of(page, size, sort, POSITION_SORTS, Sort.by("name")));
    }

    @PostMapping("/positions")
    @ResponseStatus(HttpStatus.CREATED)
    PositionView createPosition(@Valid @RequestBody PositionRequest r) {
        return positions.create(r.toCommand());
    }

    @PutMapping("/positions/{id}")
    PositionView updatePosition(@PathVariable UUID id, @Valid @RequestBody PositionRequest r) {
        return positions.update(id, r.toCommand());
    }

    @DeleteMapping("/positions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deletePosition(@PathVariable UUID id) {
        positions.delete(id);
    }
}
