package com.company.erp.modules.company.api;

import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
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

import com.company.erp.modules.company.application.BranchService;
import com.company.erp.modules.company.application.BranchService.BranchView;
import com.company.erp.modules.company.domain.Branch;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/branches")
@Tag(name = "Branches")
class BranchController {

    private static final Map<String, String> SORTS = Map.of("code", "code", "name", "name", "status", "status",
            "createdAt", "createdAt");

    record BranchRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,50}") String code,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 500) String address,
            @Size(max = 50) String phone,
            @Email @Size(max = 320) String email,
            Branch.Status status,
            Long version) {
        BranchService.BranchCommand toCommand() {
            return new BranchService.BranchCommand(code, name, address, phone, email, status, version);
        }
    }

    private final BranchService service;

    BranchController(BranchService service) {
        this.service = service;
    }

    @GetMapping
    PageResponse<BranchView> list(@RequestParam(required = false) String q,
            @RequestParam(required = false) Branch.Status status, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        return service.list(q, status, PageQuery.of(page, size, sort, SORTS, Sort.by("code")));
    }

    @GetMapping("/{id}")
    BranchView get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    BranchView create(@Valid @RequestBody BranchRequest r) {
        return service.create(r.toCommand());
    }

    @PutMapping("/{id}")
    BranchView update(@PathVariable UUID id, @Valid @RequestBody BranchRequest r) {
        return service.update(id, r.toCommand());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
