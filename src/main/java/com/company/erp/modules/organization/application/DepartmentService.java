package com.company.erp.modules.organization.application;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.access.MemberDirectory;
import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.organization.domain.Department;
import com.company.erp.modules.organization.repository.DepartmentRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.PermissionDeniedException;
import com.company.erp.shared.security.ScopeType;
import com.company.erp.shared.security.ScopedResourceDeletedEvent;

/** Department tree management. Parent changes are validated to keep the hierarchy acyclic. */
@Service
public class DepartmentService {

    public record DepartmentView(UUID id, String code, String name, String description, UUID parentId, String parentName,
            UUID branchId, UUID managerUserId, String managerName, String status, long version, Instant createdAt,
            Instant updatedAt) {
    }

    public record DepartmentCommand(String code, String name, String description, UUID parentId, UUID branchId,
            UUID managerUserId, Department.Status status, Long version) {
    }

    private final DepartmentRepository departments;
    private final CompanyDirectory companies;
    private final MemberDirectory members;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final ApplicationEventPublisher events;

    public DepartmentService(DepartmentRepository departments, CompanyDirectory companies, MemberDirectory members,
            AccessControl access, AuditPublisher audit, ApplicationEventPublisher events) {
        this.departments = departments;
        this.companies = companies;
        this.members = members;
        this.access = access;
        this.audit = audit;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public PageResponse<DepartmentView> list(String q, Department.Status status, UUID parentId, Pageable pageable) {
        requireRead();
        UUID companyId = access.requireCompanyId();
        var page = departments.search(companyId, q == null || q.isBlank() ? null : q.trim(), status, parentId, pageable);
        Map<UUID, Department> all = index(companyId);
        Map<UUID, String> managers = managerNames(companyId, page.getContent());
        return PageResponse.of(page, d -> view(d, all, managers));
    }

    /** Whole tree (flat list with parent ids), used by pickers and the org chart. */
    @Transactional(readOnly = true)
    public List<DepartmentView> all() {
        requireRead();
        UUID companyId = access.requireCompanyId();
        Map<UUID, Department> all = index(companyId);
        Map<UUID, String> managers = managerNames(companyId, all.values());
        return departments.findByCompanyIdOrderByNameAsc(companyId).stream().map(d -> view(d, all, managers)).toList();
    }

    @Transactional(readOnly = true)
    public DepartmentView get(UUID id) {
        requireRead();
        Department d = load(id);
        return view(d, index(d.getCompanyId()), managerNames(d.getCompanyId(), List.of(d)));
    }

    @Transactional
    public DepartmentView create(DepartmentCommand cmd) {
        access.require("department:create");
        UUID companyId = access.requireCompanyId();
        Department d = new Department(companyId);
        apply(d, cmd);
        departments.save(d);
        audit.record("department.created", "department", d.getId(), "Created department " + d.getName(),
                Map.of("code", d.getCode()));
        return get(d.getId());
    }

    @Transactional
    public DepartmentView update(UUID id, DepartmentCommand cmd) {
        access.require("department:update", ScopeType.DEPARTMENT, id);
        Department d = load(id);
        if (cmd.version() == null || cmd.version().longValue() != d.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The department was modified by someone else. Reload and try again.");
        }
        // Moving a department in the tree changes who manages it: company-wide authority required.
        if (!java.util.Objects.equals(d.getParentId(), cmd.parentId())) {
            access.require("department:update");
        }
        apply(d, cmd);
        departments.saveAndFlush(d);
        audit.record("department.updated", "department", d.getId(), "Updated department " + d.getName(),
                Map.of("code", d.getCode()));
        return get(d.getId());
    }

    @Transactional
    public void delete(UUID id) {
        access.require("department:delete");
        Department d = load(id);
        if (departments.existsByCompanyIdAndParentId(d.getCompanyId(), d.getId())) {
            throw ErpException.conflict("DEPARTMENT_HAS_CHILDREN", "Move or delete the sub-departments first");
        }
        events.publishEvent(new ScopedResourceDeletedEvent(d.getCompanyId(), ScopeType.DEPARTMENT, d.getId()));
        try {
            departments.delete(d);
            departments.flush();
        } catch (DataIntegrityViolationException e) {
            throw ErpException.conflict("DEPARTMENT_IN_USE", "The department still has employees");
        }
        audit.record("department.deleted", "department", d.getId(), "Deleted department " + d.getName(),
                Map.of("code", d.getCode()));
    }

    private void apply(Department d, DepartmentCommand cmd) {
        UUID companyId = d.getCompanyId();
        UUID self = d.getId();
        if (departments.codeTaken(companyId, cmd.code().trim(), self)) {
            throw ErpException.conflict("DEPARTMENT_CODE_TAKEN", "Department code already exists in this company");
        }
        if (cmd.parentId() != null) {
            Map<UUID, Department> all = index(companyId);
            if (!all.containsKey(cmd.parentId())) {
                throw ErpException.badRequest("INVALID_PARENT", "Parent department does not belong to this company");
            }
            // Walk up from the new parent: reaching this department means a cycle.
            Set<UUID> seen = new HashSet<>();
            UUID cursor = cmd.parentId();
            while (cursor != null && seen.add(cursor)) {
                if (cursor.equals(self)) {
                    throw ErpException.unprocessable("DEPARTMENT_CYCLE", "A department cannot be moved under itself or its sub-departments");
                }
                Department p = all.get(cursor);
                cursor = p == null ? null : p.getParentId();
            }
        }
        if (cmd.branchId() != null && !companies.branchExists(companyId, cmd.branchId())) {
            throw ErpException.badRequest("INVALID_BRANCH", "Branch does not belong to this company");
        }
        if (cmd.managerUserId() != null && !java.util.Objects.equals(cmd.managerUserId(), d.getManagerUserId())
                && !members.isActiveMember(companyId, cmd.managerUserId())) {
            throw ErpException.badRequest("INVALID_MANAGER", "The manager must be an active member of the company");
        }
        d.update(cmd.code(), cmd.name(), cmd.description(), cmd.parentId(), cmd.branchId(), cmd.managerUserId(), cmd.status());
    }

    private void requireRead() {
        if (!access.hasAnyScope("department:read")) {
            throw new PermissionDeniedException("department:read");
        }
    }

    private Department load(UUID id) {
        return departments.findByIdAndCompanyId(id, access.requireCompanyId())
                .orElseThrow(() -> ErpException.notFound("department"));
    }

    private Map<UUID, Department> index(UUID companyId) {
        Map<UUID, Department> m = new HashMap<>();
        departments.findByCompanyIdOrderByNameAsc(companyId).forEach(d -> m.put(d.getId(), d));
        return m;
    }

    private Map<UUID, String> managerNames(UUID companyId, java.util.Collection<Department> list) {
        Set<UUID> ids = list.stream().map(Department::getManagerUserId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        return members.find(companyId, ids).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().fullName()));
    }

    private static DepartmentView view(Department d, Map<UUID, Department> all, Map<UUID, String> managers) {
        Department parent = d.getParentId() == null ? null : all.get(d.getParentId());
        return new DepartmentView(d.getId(), d.getCode(), d.getName(), d.getDescription(), d.getParentId(),
                parent == null ? null : parent.getName(), d.getBranchId(), d.getManagerUserId(),
                managers.get(d.getManagerUserId()), d.getStatus().name(), d.getVersion() == null ? 0 : d.getVersion(),
                d.getCreatedAt(), d.getUpdatedAt());
    }
}
