package com.company.erp.modules.identity.api;

import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.identity.application.AdminUserService;
import com.company.erp.modules.identity.domain.UserStatus;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/admin/users")
@Tag(name = "Platform administration")
class AdminUserController {

    private static final Map<String, String> SORTS = Map.of("email", "email", "fullName", "fullName", "createdAt",
            "createdAt", "lastLoginAt", "lastLoginAt");

    record StatusRequest(@NotNull UserStatus status) {
    }

    private final AdminUserService service;

    AdminUserController(AdminUserService service) {
        this.service = service;
    }

    @GetMapping
    PageResponse<AdminUserService.AdminUserView> list(@RequestParam(required = false) String q,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return service.search(q, PageQuery.of(page, size, sort, SORTS, Sort.by("email")));
    }

    @PatchMapping("/{id}/status")
    AdminUserService.AdminUserView setStatus(@PathVariable UUID id, @Valid @RequestBody StatusRequest body) {
        return service.setStatus(id, body.status());
    }

    @PostMapping("/{id}/unlock")
    AdminUserService.AdminUserView unlock(@PathVariable UUID id) {
        return service.unlock(id);
    }
}
