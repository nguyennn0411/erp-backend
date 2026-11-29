package com.company.erp.modules.organization.application;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.organization.OrganizationDirectory;
import com.company.erp.modules.organization.domain.Department;
import com.company.erp.modules.organization.domain.Position;
import com.company.erp.modules.organization.repository.DepartmentRepository;
import com.company.erp.modules.organization.repository.PositionRepository;
import com.company.erp.shared.security.ScopeTargetValidator;
import com.company.erp.shared.security.ScopeType;

@Service
class OrganizationDirectoryService implements OrganizationDirectory, ScopeTargetValidator {

    private final DepartmentRepository departments;
    private final PositionRepository positions;

    OrganizationDirectoryService(DepartmentRepository departments, PositionRepository positions) {
        this.departments = departments;
        this.positions = positions;
    }

    @Override
    public ScopeType scopeType() {
        return ScopeType.DEPARTMENT;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean exists(UUID companyId, UUID scopeId) {
        return departmentExists(companyId, scopeId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean departmentExists(UUID companyId, UUID departmentId) {
        return departmentId != null && departments.existsByIdAndCompanyId(departmentId, companyId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean positionExists(UUID companyId, UUID positionId) {
        return positionId != null && positions.existsByIdAndCompanyId(positionId, companyId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<DepartmentSummary> departments(UUID companyId) {
        return departments.findByCompanyIdOrderByNameAsc(companyId).stream()
                .map(d -> new DepartmentSummary(d.getId(), d.getParentId(), d.getCode(), d.getName(), d.getManagerUserId(),
                        d.getStatus().name()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> withDescendants(UUID companyId, Collection<UUID> departmentIds) {
        if (departmentIds == null || departmentIds.isEmpty()) return Set.of();
        Map<UUID, List<UUID>> children = new HashMap<>();
        for (Department d : departments.findByCompanyIdOrderByNameAsc(companyId)) {
            if (d.getParentId() != null) children.computeIfAbsent(d.getParentId(), k -> new ArrayList<>()).add(d.getId());
        }
        Set<UUID> out = new HashSet<>();
        Deque<UUID> todo = new ArrayDeque<>(departmentIds);
        while (!todo.isEmpty()) {
            UUID id = todo.pop();
            if (out.add(id)) todo.addAll(children.getOrDefault(id, List.of()));
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, String> positionNames(UUID companyId, Collection<UUID> positionIds) {
        if (positionIds == null || positionIds.isEmpty()) return Map.of();
        return positions.findByCompanyIdAndIdIn(companyId, positionIds).stream()
                .collect(Collectors.toMap(Position::getId, Position::getName));
    }
}
