package com.company.erp.modules.employees.application;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.employees.EmployeeDirectory;
import com.company.erp.modules.employees.domain.Employee;
import com.company.erp.modules.employees.repository.EmployeeRepository;

@Service
class EmployeeDirectoryService implements EmployeeDirectory {

    private final EmployeeRepository employees;

    EmployeeDirectoryService(EmployeeRepository employees) {
        this.employees = employees;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<EmployeeRef> find(UUID companyId, UUID employeeId) {
        if (employeeId == null) return Optional.empty();
        return employees.findByIdAndCompanyId(employeeId, companyId).map(EmployeeDirectoryService::ref);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<EmployeeRef> findByUser(UUID companyId, UUID userId) {
        return employees.findByCompanyIdAndUserId(companyId, userId).map(EmployeeDirectoryService::ref);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, EmployeeRef> findAll(UUID companyId, Collection<UUID> employeeIds) {
        if (employeeIds == null || employeeIds.isEmpty()) return Map.of();
        return employees.findByCompanyIdAndIdIn(companyId, employeeIds).stream()
                .collect(Collectors.toMap(Employee::getId, EmployeeDirectoryService::ref));
    }

    @Override
    @Transactional(readOnly = true)
    public List<EmployeeRef> employedBetween(UUID companyId, LocalDate from, LocalDate to) {
        return employees.employedBetween(companyId, from, to).stream().map(EmployeeDirectoryService::ref).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<EmployeeRef> list(UUID companyId, Collection<UUID> departmentIds) {
        var all = departmentIds == null ? employees.findByCompanyIdOrderByCodeAsc(companyId)
                : departmentIds.isEmpty() ? List.<Employee>of() : employees.findByCompanyIdAndDepartmentIdInOrderByCodeAsc(companyId, departmentIds);
        return all.stream().map(EmployeeDirectoryService::ref).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Stats stats(UUID companyId) {
        return new Stats(employees.countByCompanyIdAndStatusNot(companyId, Employee.Status.TERMINATED),
                employees.countByCompanyIdAndStatus(companyId, Employee.Status.PROBATION),
                employees.countByCompanyIdAndStatus(companyId, Employee.Status.ON_LEAVE),
                employees.countByCompanyIdAndStatus(companyId, Employee.Status.TERMINATED));
    }

    static EmployeeRef ref(Employee e) {
        return new EmployeeRef(e.getId(), e.getCode(), e.getFullName(), e.getDepartmentId(), e.getUserId(), e.getStatus().name(),
                e.getHireDate(), e.getTerminationDate());
    }
}
