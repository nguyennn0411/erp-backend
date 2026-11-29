package com.company.erp.modules.access.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.access.domain.Membership;
import com.company.erp.modules.access.domain.Role;
import com.company.erp.modules.access.domain.RoleAssignment;
import com.company.erp.modules.access.repository.MemberQueryRepository;
import com.company.erp.modules.access.repository.MembershipRepository;
import com.company.erp.modules.access.repository.RoleRepository;
import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.identity.UserDirectory;
import com.company.erp.modules.identity.UserDirectory.UserSummary;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.ScopeTargetValidator;
import com.company.erp.shared.security.ScopeType;

/** Company members (users) and their role assignments. */
@Service
public class MembershipService {

    public record AssignmentView(UUID id, UUID roleId, String roleCode, String roleName, ScopeType scopeType, UUID scopeId) {
    }

    public record MemberView(UUID id, UUID userId, String email, String fullName, String status, String jobTitle,
            Instant joinedAt, boolean mfaEnabled, Instant lastLoginAt, long version, List<AssignmentView> roles) {
    }

    public record AssignmentCommand(UUID roleId, ScopeType scopeType, UUID scopeId) {
    }

    public record AddMemberCommand(String email, String fullName, String initialPassword, String jobTitle,
            List<AssignmentCommand> roles) {
    }

    private final MembershipRepository memberships;
    private final MemberQueryRepository memberQueries;
    private final RoleRepository roles;
    private final UserDirectory users;
    private final CompanyDirectory companies;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Map<ScopeType, ScopeTargetValidator> scopeValidators;

    public MembershipService(MembershipRepository memberships, MemberQueryRepository memberQueries, RoleRepository roles,
            UserDirectory users, CompanyDirectory companies, AccessControl access, AuditPublisher audit,
            List<ScopeTargetValidator> scopeValidators) {
        this.memberships = memberships;
        this.memberQueries = memberQueries;
        this.roles = roles;
        this.users = users;
        this.companies = companies;
        this.access = access;
        this.audit = audit;
        this.scopeValidators = scopeValidators.stream()
                .collect(Collectors.toMap(ScopeTargetValidator::scopeType, Function.identity()));
    }

    @Transactional(readOnly = true)
    public PageResponse<MemberView> list(String q, Membership.Status status, UUID roleId, Integer page, Integer size, String sort) {
        access.require("member:read");
        UUID companyId = access.requireCompanyId();
        var pageable = PageQuery.of(page, size, null, Map.of(), org.springframework.data.domain.Sort.unsorted());
        var result = memberQueries.search(companyId, q == null || q.isBlank() ? null : q.trim(),
                status == null ? null : status.name(), roleId, pageable.getPageNumber(), pageable.getPageSize(), sort);
        Map<UUID, Role> roleIndex = roleIndex(companyId);
        Map<UUID, Membership> loaded = memberships.findAllById(result.rows().stream().map(MemberQueryRepository.MemberRow::id).toList())
                .stream().collect(Collectors.toMap(Membership::getId, Function.identity()));
        List<MemberView> items = result.rows().stream().map(r -> new MemberView(r.id(), r.userId(), r.email(), r.fullName(),
                r.status(), r.jobTitle(), r.joinedAt(), r.mfaEnabled(), r.lastLoginAt(), r.version(),
                assignments(loaded.get(r.id()), roleIndex))).toList();
        int totalPages = (int) Math.ceil(result.total() / (double) pageable.getPageSize());
        return new PageResponse<>(items, pageable.getPageNumber(), pageable.getPageSize(), result.total(), totalPages);
    }

    @Transactional(readOnly = true)
    public MemberView get(UUID membershipId) {
        access.require("member:read");
        return view(load(membershipId));
    }

    @Transactional
    public MemberView add(AddMemberCommand cmd) {
        access.require("member:create");
        UUID companyId = access.requireCompanyId();
        UserSummary user = users.findByEmail(cmd.email()).orElse(null);
        boolean created = false;
        if (user == null) {
            if (cmd.fullName() == null || cmd.fullName().isBlank() || cmd.initialPassword() == null) {
                throw ErpException.badRequest("NEW_USER_DETAILS_REQUIRED",
                        "Full name and initial password are required for a new user");
            }
            user = users.createUser(new UserDirectory.NewUserCommand(cmd.email(), cmd.fullName(), cmd.initialPassword()));
            created = true;
        } else if (memberships.findByCompanyIdAndUserId(companyId, user.id()).isPresent()) {
            throw ErpException.conflict("ALREADY_MEMBER", "This user is already a member of the company");
        }
        Membership m = new Membership(companyId, user.id(), blankToNull(cmd.jobTitle()));
        applyAssignments(m, cmd.roles() == null ? List.of() : cmd.roles());
        memberships.save(m);
        audit.record("member.added", "member", m.getId(), "Added member " + user.email(),
                Map.of("userId", user.id().toString(), "newAccount", created, "roles", roleCodes(m)));
        return view(m);
    }

    @Transactional
    public MemberView update(UUID membershipId, String jobTitle, Membership.Status status, Long version) {
        access.require("member:update");
        Membership m = load(membershipId);
        checkVersion(m, version);
        if (status != null && status != m.getStatus()) {
            if (m.getUserId().equals(CurrentUser.id())) {
                throw ErpException.badRequest("CANNOT_CHANGE_OWN_STATUS", "You cannot suspend yourself");
            }
            if (status == Membership.Status.SUSPENDED) {
                requireAnotherOwnerIfOwner(m);
            }
        }
        String before = m.getStatus().name();
        m.update(blankToNull(jobTitle), status);
        memberships.saveAndFlush(m);
        audit.record("member.updated", "member", m.getId(), "Updated member",
                Map.of("statusBefore", before, "statusAfter", m.getStatus().name()));
        return view(m);
    }

    @Transactional
    public MemberView replaceRoles(UUID membershipId, List<AssignmentCommand> assignments, Long version) {
        access.require("member:update");
        Membership m = load(membershipId);
        checkVersion(m, version);
        Map<UUID, Role> roleIndex = roleIndex(m.getCompanyId());
        // Removing roles requires being able to grant them as well (no stripping an owner by a lesser admin).
        PermissionGuard.requireCanGrant(access, m.getAssignments().stream()
                .map(a -> roleIndex.get(a.getRoleId())).filter(r -> r != null)
                .flatMap(r -> r.getPermissions().stream()).collect(Collectors.toSet()));
        List<String> before = roleCodes(m);
        boolean wasOwner = isOwner(m, roleIndex);
        m.clearAssignments();
        applyAssignments(m, assignments);
        if (wasOwner && !isOwner(m, roleIndex)) {
            requireAnotherActiveOwner(m);
        }
        memberships.saveAndFlush(m);
        audit.record("member.roles_changed", "member", m.getId(), "Changed member roles",
                Map.of("before", before, "after", roleCodes(m)));
        return view(m);
    }

    @Transactional
    public void remove(UUID membershipId) {
        access.require("member:delete");
        Membership m = load(membershipId);
        if (m.getUserId().equals(CurrentUser.id())) {
            throw ErpException.badRequest("CANNOT_REMOVE_SELF", "You cannot remove yourself from the company");
        }
        requireAnotherOwnerIfOwner(m);
        PermissionGuard.requireCanGrant(access, m.getAssignments().stream()
                .map(a -> roleIndex(m.getCompanyId()).get(a.getRoleId())).filter(r -> r != null)
                .flatMap(r -> r.getPermissions().stream()).collect(Collectors.toSet()));
        memberships.delete(m);
        audit.record("member.removed", "member", m.getId(), "Removed member from company",
                Map.of("userId", m.getUserId().toString()));
    }

    private void applyAssignments(Membership m, List<AssignmentCommand> commands) {
        Map<UUID, Role> roleIndex = roleIndex(m.getCompanyId());
        Set<String> granted = new HashSet<>();
        for (AssignmentCommand a : commands) {
            Role role = roleIndex.get(a.roleId());
            if (role == null) {
                throw ErpException.badRequest("UNKNOWN_ROLE", "Role does not belong to this company");
            }
            ScopeType scope = a.scopeType() == null ? ScopeType.COMPANY : a.scopeType();
            switch (scope) {
                case COMPANY -> { }
                case BRANCH -> {
                    if (a.scopeId() == null || !companies.branchExists(m.getCompanyId(), a.scopeId())) {
                        throw ErpException.badRequest("INVALID_SCOPE", "Branch does not belong to this company");
                    }
                }
                default -> {
                    ScopeTargetValidator validator = scopeValidators.get(scope);
                    if (validator == null) {
                        throw ErpException.badRequest("SCOPE_TYPE_NOT_SUPPORTED",
                                "Scope type " + scope + " is not available yet");
                    }
                    if (a.scopeId() == null || !validator.exists(m.getCompanyId(), a.scopeId())) {
                        throw ErpException.badRequest("INVALID_SCOPE",
                                "The " + scope.name().toLowerCase() + " does not belong to this company");
                    }
                }
            }
            if (role.isOwnerRole() && scope != ScopeType.COMPANY) {
                throw ErpException.badRequest("INVALID_SCOPE", "The owner role can only be assigned company-wide");
            }
            granted.addAll(role.getPermissions());
            m.assign(role.getId(), scope, a.scopeId(), CurrentUser.id());
        }
        PermissionGuard.requireCanGrant(access, granted);
    }

    private void requireAnotherOwnerIfOwner(Membership m) {
        if (isOwner(m, roleIndex(m.getCompanyId()))) {
            requireAnotherActiveOwner(m);
        }
    }

    /** Must be evaluated against the persisted state of OTHER memberships, independent of m's pending changes. */
    private void requireAnotherActiveOwner(Membership m) {
        if (memberships.countActiveOwnersExcluding(m.getCompanyId(), m.getId()) == 0) {
            throw ErpException.unprocessable("LAST_OWNER", "A company must keep at least one active owner");
        }
    }

    private static boolean isOwner(Membership m, Map<UUID, Role> roleIndex) {
        return m.getAssignments().stream().anyMatch(a -> a.getScopeType() == ScopeType.COMPANY
                && roleIndex.containsKey(a.getRoleId()) && roleIndex.get(a.getRoleId()).isOwnerRole());
    }

    private void checkVersion(Membership m, Long version) {
        if (version == null || version.longValue() != m.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The member was modified by someone else. Reload and try again.");
        }
    }

    private Membership load(UUID id) {
        return memberships.findByIdAndCompanyId(id, access.requireCompanyId())
                .orElseThrow(() -> ErpException.notFound("member"));
    }

    private Map<UUID, Role> roleIndex(UUID companyId) {
        return roles.findByCompanyIdOrderBySystemRoleDescNameAsc(companyId).stream()
                .collect(Collectors.toMap(Role::getId, Function.identity()));
    }

    private List<String> roleCodes(Membership m) {
        Map<UUID, Role> idx = roleIndex(m.getCompanyId());
        List<String> out = new ArrayList<>();
        for (RoleAssignment a : m.getAssignments()) {
            Role r = idx.get(a.getRoleId());
            out.add((r == null ? "?" : r.getCode()) + (a.getScopeType() == ScopeType.COMPANY ? "" : "@" + a.getScopeType() + ":" + a.getScopeId()));
        }
        return out;
    }

    private static List<AssignmentView> assignments(Membership m, Map<UUID, Role> idx) {
        if (m == null) return List.of();
        return m.getAssignments().stream().map(a -> {
            Role r = idx.get(a.getRoleId());
            return new AssignmentView(a.getId(), a.getRoleId(), r == null ? null : r.getCode(), r == null ? null : r.getName(),
                    a.getScopeType(), a.getScopeId());
        }).toList();
    }

    private MemberView view(Membership m) {
        UserSummary u = users.findById(m.getUserId()).orElseThrow(() -> ErpException.notFound("user"));
        return new MemberView(m.getId(), m.getUserId(), u.email(), u.fullName(), m.getStatus().name(), m.getJobTitle(),
                m.getJoinedAt(), u.mfaEnabled(), null, m.getVersion() == null ? 0 : m.getVersion(),
                assignments(m, roleIndex(m.getCompanyId())));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
