package com.company.erp.modules.access.api;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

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

import com.company.erp.modules.access.application.MembershipService;
import com.company.erp.modules.access.application.MembershipService.AssignmentCommand;
import com.company.erp.modules.access.application.MembershipService.MemberView;
import com.company.erp.modules.access.application.MyAccessService;
import com.company.erp.modules.access.application.RoleService;
import com.company.erp.modules.access.application.RoleService.RoleView;
import com.company.erp.modules.access.domain.Membership;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.ScopeType;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Access control: members, roles, permissions")
class AccessController {

    record AssignmentRequest(@NotNull UUID roleId, ScopeType scopeType, UUID scopeId) {
        AssignmentCommand toCommand() {
            return new AssignmentCommand(roleId, scopeType, scopeId);
        }
    }

    record AddMemberRequest(@NotBlank @Email @Size(max = 320) String email, @Size(max = 200) String fullName,
            @Size(max = 128) String initialPassword, @Size(max = 150) String jobTitle,
            List<@Valid AssignmentRequest> roles) {
    }

    record UpdateMemberRequest(@Size(max = 150) String jobTitle, Membership.Status status, @NotNull Long version) {
    }

    record ReplaceRolesRequest(@NotNull List<@Valid AssignmentRequest> roles, @NotNull Long version) {
    }

    record RoleRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_]{2,50}") String code, @NotBlank @Size(max = 100) String name,
            @Size(max = 500) String description, @NotNull Set<@NotBlank String> permissions, Long version) {
        RoleService.RoleCommand toCommand() {
            return new RoleService.RoleCommand(code, name, description, permissions, version);
        }
    }

    private final MembershipService members;
    private final RoleService roles;
    private final MyAccessService myAccess;

    AccessController(MembershipService members, RoleService roles, MyAccessService myAccess) {
        this.members = members;
        this.roles = roles;
        this.myAccess = myAccess;
    }

    // ---- Me ----

    @GetMapping("/me/companies")
    @Operation(summary = "Companies the current user can switch to")
    List<MyAccessService.MyCompany> myCompanies() {
        return myAccess.myCompanies();
    }

    @GetMapping("/me/access")
    @Operation(summary = "Effective roles and permissions in the active company")
    MyAccessService.MyAccess access() {
        return myAccess.myAccess();
    }

    // ---- Members ----

    @GetMapping("/members")
    PageResponse<MemberView> listMembers(@RequestParam(required = false) String q,
            @RequestParam(required = false) Membership.Status status, @RequestParam(required = false) UUID roleId,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return members.list(q, status, roleId, page, size, sort);
    }

    @GetMapping("/members/{id}")
    MemberView getMember(@PathVariable UUID id) {
        return members.get(id);
    }

    @PostMapping("/members")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add an existing user by email, or create a new user with an initial password")
    MemberView addMember(@Valid @RequestBody AddMemberRequest r) {
        return members.add(new MembershipService.AddMemberCommand(r.email(), r.fullName(), r.initialPassword(), r.jobTitle(),
                r.roles() == null ? List.of() : r.roles().stream().map(AssignmentRequest::toCommand).toList()));
    }

    @PatchMapping("/members/{id}")
    MemberView updateMember(@PathVariable UUID id, @Valid @RequestBody UpdateMemberRequest r) {
        return members.update(id, r.jobTitle(), r.status(), r.version());
    }

    @PutMapping("/members/{id}/roles")
    MemberView replaceRoles(@PathVariable UUID id, @Valid @RequestBody ReplaceRolesRequest r) {
        return members.replaceRoles(id, r.roles().stream().map(AssignmentRequest::toCommand).toList(), r.version());
    }

    @DeleteMapping("/members/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeMember(@PathVariable UUID id) {
        members.remove(id);
    }

    // ---- Roles & permissions ----

    @GetMapping("/permissions")
    List<RoleService.PermissionView> permissions() {
        return roles.catalog();
    }

    @GetMapping("/roles")
    List<RoleView> listRoles() {
        return roles.list();
    }

    @GetMapping("/roles/{id}")
    RoleView getRole(@PathVariable UUID id) {
        return roles.get(id);
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    RoleView createRole(@Valid @RequestBody RoleRequest r) {
        return roles.create(r.toCommand());
    }

    @PutMapping("/roles/{id}")
    RoleView updateRole(@PathVariable UUID id, @Valid @RequestBody RoleRequest r) {
        return roles.update(id, r.toCommand());
    }

    @DeleteMapping("/roles/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteRole(@PathVariable UUID id) {
        roles.delete(id);
    }
}
