package com.company.erp.modules.employees;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Public read API of the employees module (directory data only, never private fields). */
public interface EmployeeDirectory {

    Optional<EmployeeRef> find(UUID companyId, UUID employeeId);

    Optional<EmployeeRef> findByUser(UUID companyId, UUID userId);

    Map<UUID, EmployeeRef> findAll(UUID companyId, Collection<UUID> employeeIds);

    /** Employees employed at some point during the period (payroll). */
    List<EmployeeRef> employedBetween(UUID companyId, LocalDate from, LocalDate to);

    /** Non-filtered listing for authorization filters: departmentIds == null means all employees. */
    List<EmployeeRef> list(UUID companyId, Collection<UUID> departmentIds);

    Stats stats(UUID companyId);

    record EmployeeRef(UUID id, String code, String fullName, UUID departmentId, UUID userId, String status,
            LocalDate hireDate, LocalDate terminationDate) {
        public boolean terminated() {
            return "TERMINATED".equals(status);
        }
    }

    record Stats(long employed, long probation, long onLeave, long terminated) {
    }
}
