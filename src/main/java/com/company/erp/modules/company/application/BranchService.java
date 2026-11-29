package com.company.erp.modules.company.application;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.company.BranchDeletedEvent;
import com.company.erp.modules.company.domain.Branch;
import com.company.erp.modules.company.repository.BranchRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.PermissionDeniedException;
import com.company.erp.shared.security.ScopeType;

/**
 * Branch management with resource-level access: company-wide grants see every branch, branch-scoped
 * grants (e.g. a branch manager) only see and edit their own branches.
 */
@Service
public class BranchService {

    private static final UUID NONE = new UUID(0, 0);

    public record BranchView(UUID id, String code, String name, String address, String phone, String email,
            String status, long version, Instant createdAt, Instant updatedAt) {
        static BranchView of(Branch b) {
            return new BranchView(b.getId(), b.getCode(), b.getName(), b.getAddress(), b.getPhone(), b.getEmail(),
                    b.getStatus().name(), b.getVersion(), b.getCreatedAt(), b.getUpdatedAt());
        }
    }

    public record BranchCommand(String code, String name, String address, String phone, String email,
            Branch.Status status, Long version) {
    }

    private final BranchRepository branches;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final ApplicationEventPublisher events;

    public BranchService(BranchRepository branches, AccessControl access, AuditPublisher audit,
            ApplicationEventPublisher events) {
        this.branches = branches;
        this.access = access;
        this.audit = audit;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public PageResponse<BranchView> list(String q, Branch.Status status, Pageable pageable) {
        UUID companyId = access.requireCompanyId();
        boolean companyWide = access.has("branch:read");
        Set<UUID> ids = companyWide ? Set.of() : access.scopedResourceIds("branch:read", ScopeType.BRANCH);
        if (!companyWide && ids.isEmpty()) {
            throw new PermissionDeniedException("branch:read");
        }
        String query = q == null || q.isBlank() ? null : q.trim();
        return PageResponse.of(branches.search(companyId, query, status, !companyWide, ids.isEmpty() ? Set.of(NONE) : ids,
                pageable), BranchView::of);
    }

    @Transactional(readOnly = true)
    public BranchView get(UUID id) {
        access.require("branch:read", ScopeType.BRANCH, id);
        return BranchView.of(load(id));
    }

    @Transactional
    public BranchView create(BranchCommand cmd) {
        access.require("branch:create");
        UUID companyId = access.requireCompanyId();
        if (branches.codeTaken(companyId, cmd.code().trim(), NONE)) {
            throw ErpException.conflict("BRANCH_CODE_TAKEN", "Branch code already exists in this company");
        }
        Branch b = new Branch(companyId, cmd.code(), cmd.name());
        b.update(cmd.code(), cmd.name(), cmd.address(), cmd.phone(), cmd.email(), cmd.status());
        branches.save(b);
        audit.record("branch.created", "branch", b.getId(), "Created branch " + b.getName(), Map.of("code", b.getCode()));
        return BranchView.of(b);
    }

    @Transactional
    public BranchView update(UUID id, BranchCommand cmd) {
        access.require("branch:update", ScopeType.BRANCH, id);
        Branch b = load(id);
        if (cmd.version() == null || cmd.version().longValue() != b.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The branch was modified by someone else. Reload and try again.");
        }
        if (branches.codeTaken(b.getCompanyId(), cmd.code().trim(), b.getId())) {
            throw ErpException.conflict("BRANCH_CODE_TAKEN", "Branch code already exists in this company");
        }
        b.update(cmd.code(), cmd.name(), cmd.address(), cmd.phone(), cmd.email(), cmd.status());
        branches.saveAndFlush(b);
        audit.record("branch.updated", "branch", b.getId(), "Updated branch " + b.getName(), Map.of("code", b.getCode()));
        return BranchView.of(b);
    }

    @Transactional
    public void delete(UUID id) {
        access.require("branch:delete");
        Branch b = load(id);
        branches.delete(b);
        events.publishEvent(new BranchDeletedEvent(b.getCompanyId(), b.getId()));
        audit.record("branch.deleted", "branch", b.getId(), "Deleted branch " + b.getName(), Map.of("code", b.getCode()));
    }

    /** Loads a branch only within the current company: ids of other tenants resolve to 404 (no IDOR). */
    private Branch load(UUID id) {
        return branches.findByIdAndCompanyId(id, access.requireCompanyId())
                .orElseThrow(() -> ErpException.notFound("branch"));
    }
}
