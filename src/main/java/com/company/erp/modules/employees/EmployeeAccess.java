package com.company.erp.modules.employees;

import java.util.Optional;

import org.springframework.stereotype.Component;

import com.company.erp.modules.employees.EmployeeDirectory.EmployeeRef;
import com.company.erp.modules.organization.DepartmentAccess;
import com.company.erp.modules.organization.DepartmentAccess.DepartmentFilter;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.PermissionDeniedException;

/**
 * Employee-level authorization shared by HR modules (attendance, leave, KPI): a permission applies to an
 * employee when it is granted company-wide or for the employee's department (incl. parent departments).
 * "Self" (the employee linked to the current user) is a separate, explicit concept used for self-service.
 */
@Component
public class EmployeeAccess {

    private final AccessControl access;
    private final DepartmentAccess departments;
    private final EmployeeDirectory employees;

    public EmployeeAccess(AccessControl access, DepartmentAccess departments, EmployeeDirectory employees) {
        this.access = access;
        this.departments = departments;
        this.employees = employees;
    }

    public DepartmentFilter filter(String permission) {
        return departments.filter(permission);
    }

    public DepartmentFilter requireAny(String permission) {
        return departments.requireAny(permission);
    }

    public boolean can(String permission, EmployeeRef employee) {
        return departments.canAccess(permission, employee.departmentId());
    }

    public void require(String permission, EmployeeRef employee) {
        if (!can(permission, employee)) throw new PermissionDeniedException(permission);
    }

    public boolean isSelf(EmployeeRef employee) {
        return employee.userId() != null && employee.userId().equals(CurrentUser.id());
    }

    public Optional<EmployeeRef> currentEmployee() {
        return employees.findByUser(access.requireCompanyId(), CurrentUser.id());
    }

    /** The employee profile linked to the current user, required for self-service endpoints. */
    public EmployeeRef requireCurrentEmployee() {
        return currentEmployee().orElseThrow(() -> ErpException.unprocessable("NO_EMPLOYEE_PROFILE",
                "Your account is not linked to an employee profile in this company"));
    }

    /** Loads an employee of the current company (404 for other tenants). */
    public EmployeeRef load(java.util.UUID employeeId) {
        return employees.find(access.requireCompanyId(), employeeId).orElseThrow(() -> ErpException.notFound("employee"));
    }
}
