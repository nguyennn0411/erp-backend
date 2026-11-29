package com.company.erp.modules.organization.application;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.organization.domain.Position;
import com.company.erp.modules.organization.repository.DepartmentRepository;
import com.company.erp.modules.organization.repository.PositionRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.PermissionDeniedException;

/** Job positions (chức danh). */
@Service
public class PositionService {

    public record PositionView(UUID id, String code, String name, UUID departmentId, Short level, String description,
            String status, long version, Instant createdAt, Instant updatedAt) {
        static PositionView of(Position p) {
            return new PositionView(p.getId(), p.getCode(), p.getName(), p.getDepartmentId(), p.getLevel(),
                    p.getDescription(), p.getStatus().name(), p.getVersion() == null ? 0 : p.getVersion(),
                    p.getCreatedAt(), p.getUpdatedAt());
        }
    }

    public record PositionCommand(String code, String name, UUID departmentId, Short level, String description,
            Position.Status status, Long version) {
    }

    private final PositionRepository positions;
    private final DepartmentRepository departments;
    private final AccessControl access;
    private final AuditPublisher audit;

    public PositionService(PositionRepository positions, DepartmentRepository departments, AccessControl access,
            AuditPublisher audit) {
        this.positions = positions;
        this.departments = departments;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PageResponse<PositionView> list(String q, Position.Status status, UUID departmentId, Pageable pageable) {
        if (!access.hasAnyScope("position:read")) throw new PermissionDeniedException("position:read");
        return PageResponse.of(positions.search(access.requireCompanyId(), q == null || q.isBlank() ? null : q.trim(),
                status, departmentId, pageable), PositionView::of);
    }

    @Transactional
    public PositionView create(PositionCommand cmd) {
        access.require("position:create");
        Position p = new Position(access.requireCompanyId());
        apply(p, cmd);
        positions.save(p);
        audit.record("position.created", "position", p.getId(), "Created position " + p.getName(), Map.of("code", p.getCode()));
        return PositionView.of(p);
    }

    @Transactional
    public PositionView update(UUID id, PositionCommand cmd) {
        access.require("position:update");
        Position p = load(id);
        if (cmd.version() == null || cmd.version().longValue() != p.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The position was modified by someone else. Reload and try again.");
        }
        apply(p, cmd);
        positions.saveAndFlush(p);
        audit.record("position.updated", "position", p.getId(), "Updated position " + p.getName(), Map.of("code", p.getCode()));
        return PositionView.of(p);
    }

    @Transactional
    public void delete(UUID id) {
        access.require("position:delete");
        Position p = load(id);
        try {
            positions.delete(p);
            positions.flush();
        } catch (DataIntegrityViolationException e) {
            throw ErpException.conflict("POSITION_IN_USE", "The position is still assigned to employees");
        }
        audit.record("position.deleted", "position", p.getId(), "Deleted position " + p.getName(), Map.of("code", p.getCode()));
    }

    private void apply(Position p, PositionCommand cmd) {
        if (positions.codeTaken(p.getCompanyId(), cmd.code().trim(), p.getId())) {
            throw ErpException.conflict("POSITION_CODE_TAKEN", "Position code already exists in this company");
        }
        if (cmd.departmentId() != null && !departments.existsByIdAndCompanyId(cmd.departmentId(), p.getCompanyId())) {
            throw ErpException.badRequest("INVALID_DEPARTMENT", "Department does not belong to this company");
        }
        p.update(cmd.code(), cmd.name(), cmd.departmentId(), cmd.level(), cmd.description(), cmd.status());
    }

    private Position load(UUID id) {
        return positions.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("position"));
    }
}
