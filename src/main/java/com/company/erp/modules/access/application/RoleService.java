package com.company.erp.modules.access.application;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.access.domain.Permission;
import com.company.erp.modules.access.domain.Role;
import com.company.erp.modules.access.repository.PermissionRepository;
import com.company.erp.modules.access.repository.RoleRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;

@Service
public class RoleService {

    public record PermissionView(String code, String module, String resource, String action, String description) {
    }

    public record RoleView(UUID id, String code, String name, String description, boolean systemRole, boolean editable,
            List<String> permissions, long memberCount, long version, Instant updatedAt) {
    }

    public record RoleCommand(String code, String name, String description, Set<String> permissions, Long version) {
    }

    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final AccessControl access;
    private final AuditPublisher audit;

    public RoleService(RoleRepository roles, PermissionRepository permissions, AccessControl access, AuditPublisher audit) {
        this.roles = roles;
        this.permissions = permissions;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<PermissionView> catalog() {
        access.require("role:read");
        return permissions.findAllByOrderByModuleAscResourceAscActionAsc().stream()
                .map(p -> new PermissionView(p.getCode(), p.getModule(), p.getResource(), p.getAction(), p.getDescription()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<RoleView> list() {
        access.require("role:read");
        UUID companyId = access.requireCompanyId();
        Map<UUID, Long> counts = new HashMap<>();
        for (Object[] row : roles.memberCountsByRole(companyId)) {
            counts.put((UUID) row[0], (Long) row[1]);
        }
        return roles.findByCompanyIdOrderBySystemRoleDescNameAsc(companyId).stream()
                .map(r -> toView(r, counts.getOrDefault(r.getId(), 0L))).toList();
    }

    @Transactional(readOnly = true)
    public RoleView get(UUID id) {
        access.require("role:read");
        Role r = load(id);
        return toView(r, roles.countAssignments(r.getId()));
    }

    @Transactional
    public RoleView create(RoleCommand cmd) {
        access.require("role:create");
        UUID companyId = access.requireCompanyId();
        String code = cmd.code().trim().toUpperCase();
        if (roles.codeExists(companyId, code)) {
            throw ErpException.conflict("ROLE_CODE_TAKEN", "Role code already exists");
        }
        Set<String> perms = validatePermissions(cmd.permissions());
        Role r = roles.save(new Role(companyId, code, cmd.name().trim(), cmd.description(), false, perms));
        audit.record("role.created", "role", r.getId(), "Created role " + r.getName(),
                Map.of("code", code, "permissions", new TreeSet<>(perms)));
        return toView(r, 0);
    }

    @Transactional
    public RoleView update(UUID id, RoleCommand cmd) {
        access.require("role:update");
        Role r = load(id);
        if (r.isOwnerRole()) {
            throw ErpException.unprocessable("OWNER_ROLE_IMMUTABLE", "The owner role cannot be modified");
        }
        if (cmd.version() == null || cmd.version().longValue() != r.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The role was modified by someone else. Reload and try again.");
        }
        // Prevent removing permissions the caller could not grant either.
        PermissionGuard.requireCanGrant(access, r.getPermissions());
        Set<String> perms = validatePermissions(cmd.permissions());
        Set<String> before = new TreeSet<>(r.getPermissions());
        r.rename(cmd.name().trim(), cmd.description());
        r.replacePermissions(perms);
        roles.saveAndFlush(r);
        audit.record("role.updated", "role", r.getId(), "Updated role " + r.getName(),
                Map.of("before", before, "after", new TreeSet<>(perms)));
        return toView(r, roles.countAssignments(r.getId()));
    }

    @Transactional
    public void delete(UUID id) {
        access.require("role:delete");
        Role r = load(id);
        if (r.isSystemRole()) {
            throw ErpException.unprocessable("SYSTEM_ROLE_UNDELETABLE", "System roles cannot be deleted");
        }
        if (roles.countAssignments(r.getId()) > 0) {
            throw ErpException.conflict("ROLE_IN_USE", "Unassign this role from all members before deleting it");
        }
        roles.delete(r);
        audit.record("role.deleted", "role", r.getId(), "Deleted role " + r.getName(), Map.of("code", r.getCode()));
    }

    private Set<String> validatePermissions(Set<String> requested) {
        Set<String> codes = requested == null ? Set.of() : requested;
        Set<String> known = permissions.findAllById(codes).stream().map(Permission::getCode).collect(Collectors.toSet());
        if (known.size() != codes.size()) {
            throw ErpException.badRequest("UNKNOWN_PERMISSION", "One or more permissions do not exist");
        }
        PermissionGuard.requireCanGrant(access, codes);
        return codes;
    }

    Role load(UUID id) {
        return roles.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("role"));
    }

    static RoleView toView(Role r, long members) {
        return new RoleView(r.getId(), r.getCode(), r.getName(), r.getDescription(), r.isSystemRole(), !r.isOwnerRole(),
                r.getPermissions().stream().sorted().toList(), members, r.getVersion(), r.getUpdatedAt());
    }
}
