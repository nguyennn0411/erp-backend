package com.company.erp.modules.employees.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.access.MemberDirectory;
import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.employees.domain.Employee;
import com.company.erp.modules.employees.repository.EmployeeRepository;
import com.company.erp.modules.organization.DepartmentAccess;
import com.company.erp.modules.organization.DepartmentAccess.DepartmentFilter;
import com.company.erp.modules.organization.OrganizationDirectory;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.export.Csv;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.PermissionDeniedException;
import com.company.erp.shared.security.SecretEncryptor;

/**
 * Employee profiles with department-level authorization and a separately protected private section.
 * Private values (national id, bank account, ...) are never written to the audit log.
 */
@Service
public class EmployeeService {

    private static final UUID NONE = new UUID(0, 0);

    public record EmployeeView(UUID id, String code, String fullName, String workEmail, String workPhone, UUID userId,
            UUID departmentId, String departmentName, UUID positionId, String positionName, UUID branchId, UUID managerId,
            String managerName, String employmentType, String status, LocalDate hireDate, LocalDate terminationDate,
            long version, Instant createdAt, Instant updatedAt) {
    }

    public record PrivateInfo(String gender, LocalDate dateOfBirth, String personalEmail, String personalPhone,
            String address, String nationalId, String bankName, String bankAccount, String emergencyContactName,
            String emergencyContactPhone) {
    }

    /** {@code privateAccess}: NONE, READ or WRITE for the current user. */
    public record EmployeeDetail(EmployeeView employee, PrivateInfo privateInfo, String privateAccess, boolean self,
            boolean canEdit) {
    }

    public record WorkCommand(String code, String fullName, String workEmail, String workPhone, UUID userId, UUID departmentId,
            UUID positionId, UUID branchId, UUID managerId, Employee.EmploymentType employmentType, Employee.Status status,
            LocalDate hireDate, LocalDate terminationDate, Long version) {
        Employee.Work toWork() {
            return new Employee.Work(code, fullName, workEmail, workPhone, userId, departmentId, positionId, branchId, managerId,
                    employmentType, status, hireDate, terminationDate);
        }
    }

    public record PrivateCommand(Employee.Gender gender, LocalDate dateOfBirth, String personalEmail, String personalPhone,
            String address, String nationalId, String bankName, String bankAccount, String emergencyContactName,
            String emergencyContactPhone) {
    }

    public record ContactCommand(String personalEmail, String personalPhone, String address, String emergencyContactName,
            String emergencyContactPhone) {
    }

    public record OrgNode(UUID id, UUID parentId, String code, String name, String status, UUID managerUserId,
            String managerName, long headcount) {
    }

    public record OrgChart(List<OrgNode> departments, long unassignedHeadcount, long totalHeadcount) {
    }

    private final EmployeeRepository employees;
    private final OrganizationDirectory organization;
    private final DepartmentAccess departmentAccess;
    private final CompanyDirectory companies;
    private final MemberDirectory members;
    private final AccessControl access;
    private final SecretEncryptor encryptor;
    private final AuditPublisher audit;

    public EmployeeService(EmployeeRepository employees, OrganizationDirectory organization, DepartmentAccess departmentAccess,
            CompanyDirectory companies, MemberDirectory members, AccessControl access, SecretEncryptor encryptor,
            AuditPublisher audit) {
        this.employees = employees;
        this.organization = organization;
        this.departmentAccess = departmentAccess;
        this.companies = companies;
        this.members = members;
        this.access = access;
        this.encryptor = encryptor;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PageResponse<EmployeeView> list(String q, UUID departmentId, Employee.Status status, Employee.EmploymentType type,
            Pageable pageable) {
        DepartmentFilter filter = departmentAccess.requireAny("employee:read");
        UUID companyId = access.requireCompanyId();
        var page = employees.search(companyId, q == null || q.isBlank() ? null : q.trim(), departmentId, status, type,
                !filter.all(), filter.ids().isEmpty() ? Set.of(NONE) : filter.ids(), pageable);
        Names names = names(companyId, page.getContent());
        return PageResponse.of(page, e -> view(e, names));
    }

    @Transactional(readOnly = true)
    public EmployeeDetail get(UUID id) {
        Employee e = load(id);
        boolean self = isSelf(e);
        if (!self && !departmentAccess.canAccess("employee:read", e.getDepartmentId())) {
            throw new PermissionDeniedException("employee:read");
        }
        return detail(e, self);
    }

    @Transactional(readOnly = true)
    public EmployeeDetail me() {
        Employee e = employees.findByCompanyIdAndUserId(access.requireCompanyId(), CurrentUser.id())
                .orElseThrow(() -> ErpException.unprocessable("NO_EMPLOYEE_PROFILE",
                        "Your account is not linked to an employee profile in this company"));
        return detail(e, true);
    }

    @Transactional
    public EmployeeDetail create(WorkCommand cmd, PrivateCommand privateCmd) {
        departmentAccess.require("employee:create", cmd.departmentId());
        UUID companyId = access.requireCompanyId();
        Employee e = new Employee(companyId);
        applyWork(e, cmd);
        if (privateCmd != null) {
            departmentAccess.require("employee_private:update", cmd.departmentId());
            applyPrivate(e, privateCmd);
        }
        employees.save(e);
        audit.record("employee.created", "employee", e.getId(), "Created employee " + e.getFullName(),
                Map.of("code", e.getCode(), "linkedUser", e.getUserId() != null));
        return detail(e, isSelf(e));
    }

    @Transactional
    public EmployeeDetail update(UUID id, WorkCommand cmd) {
        Employee e = load(id);
        departmentAccess.require("employee:update", e.getDepartmentId());
        if (!Objects.equals(e.getDepartmentId(), cmd.departmentId())) {
            departmentAccess.require("employee:update", cmd.departmentId());
        }
        checkVersion(e, cmd.version());
        String statusBefore = e.getStatus().name();
        applyWork(e, cmd);
        employees.saveAndFlush(e);
        audit.record("employee.updated", "employee", e.getId(), "Updated employee " + e.getFullName(),
                Map.of("code", e.getCode(), "statusBefore", statusBefore, "statusAfter", e.getStatus().name()));
        return detail(e, isSelf(e));
    }

    @Transactional
    public EmployeeDetail updatePrivate(UUID id, PrivateCommand cmd, Long version) {
        Employee e = load(id);
        departmentAccess.require("employee_private:update", e.getDepartmentId());
        checkVersion(e, version);
        applyPrivate(e, cmd);
        employees.saveAndFlush(e);
        // Field names only: private values must never reach the audit log.
        audit.record("employee.private_updated", "employee", e.getId(), "Updated private profile of " + e.getFullName(),
                Map.of());
        return detail(e, isSelf(e));
    }

    @Transactional
    public EmployeeDetail updateMyContact(ContactCommand cmd, Long version) {
        Employee e = employees.findByCompanyIdAndUserId(access.requireCompanyId(), CurrentUser.id())
                .orElseThrow(() -> ErpException.unprocessable("NO_EMPLOYEE_PROFILE",
                        "Your account is not linked to an employee profile in this company"));
        checkVersion(e, version);
        e.updateContact(cmd.personalEmail(), cmd.personalPhone(), cmd.address(), cmd.emergencyContactName(),
                cmd.emergencyContactPhone());
        employees.saveAndFlush(e);
        audit.record("employee.contact_self_updated", "employee", e.getId(), "Employee updated own contact details", Map.of());
        return detail(e, true);
    }

    @Transactional
    public void delete(UUID id) {
        Employee e = load(id);
        departmentAccess.require("employee:delete", e.getDepartmentId());
        try {
            employees.delete(e);
            employees.flush();
        } catch (DataIntegrityViolationException ex) {
            throw ErpException.conflict("EMPLOYEE_IN_USE",
                    "The employee has HR records (attendance, leave, payroll). Terminate the employee instead.");
        }
        audit.record("employee.deleted", "employee", e.getId(), "Deleted employee " + e.getFullName(), Map.of("code", e.getCode()));
    }

    /** CSV of directory fields only (no private data, no salary). */
    @Transactional(readOnly = true)
    public byte[] exportCsv(String q, UUID departmentId, Employee.Status status) {
        DepartmentFilter filter = departmentAccess.requireAny("employee:export");
        UUID companyId = access.requireCompanyId();
        var page = employees.search(companyId, q == null || q.isBlank() ? null : q.trim(), departmentId, status, null,
                !filter.all(), filter.ids().isEmpty() ? Set.of(NONE) : filter.ids(), PageRequest.of(0, 10_000, Sort.by("code")));
        Names names = names(companyId, page.getContent());
        Csv csv = new Csv().row("code", "full_name", "work_email", "work_phone", "department", "position", "manager",
                "employment_type", "status", "hire_date", "termination_date");
        for (Employee e : page.getContent()) {
            EmployeeView v = view(e, names);
            csv.row(v.code(), v.fullName(), v.workEmail(), v.workPhone(), v.departmentName(), v.positionName(), v.managerName(),
                    v.employmentType(), v.status(), v.hireDate(), v.terminationDate());
        }
        audit.record("employee.exported", "employee", null, "Exported employee list", Map.of("rows", page.getNumberOfElements()));
        return csv.bytes();
    }

    @Transactional(readOnly = true)
    public OrgChart orgChart() {
        if (!access.hasAnyScope("department:read")) throw new PermissionDeniedException("department:read");
        UUID companyId = access.requireCompanyId();
        Map<UUID, Long> counts = new HashMap<>();
        long unassigned = 0;
        long total = 0;
        for (var row : employees.headcountByDepartment(companyId)) {
            total += row.getCount();
            if (row.getDepartmentId() == null) unassigned += row.getCount();
            else counts.put(row.getDepartmentId(), row.getCount());
        }
        var departments = organization.departments(companyId);
        Map<UUID, String> managers = members.find(companyId, departments.stream()
                .map(OrganizationDirectory.DepartmentSummary::managerUserId).filter(Objects::nonNull).toList())
                .entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, en -> en.getValue().fullName()));
        List<OrgNode> nodes = departments.stream().map(d -> new OrgNode(d.id(), d.parentId(), d.code(), d.name(), d.status(),
                d.managerUserId(), managers.get(d.managerUserId()), counts.getOrDefault(d.id(), 0L))).toList();
        return new OrgChart(nodes, unassigned, total);
    }

    // ---------------------------------------------------------------------------------------------------------

    private void applyWork(Employee e, WorkCommand cmd) {
        UUID companyId = e.getCompanyId();
        if (employees.codeTaken(companyId, cmd.code().trim(), e.getId())) {
            throw ErpException.conflict("EMPLOYEE_CODE_TAKEN", "Employee code already exists in this company");
        }
        if (cmd.departmentId() != null && !organization.departmentExists(companyId, cmd.departmentId())) {
            throw ErpException.badRequest("INVALID_DEPARTMENT", "Department does not belong to this company");
        }
        if (cmd.positionId() != null && !organization.positionExists(companyId, cmd.positionId())) {
            throw ErpException.badRequest("INVALID_POSITION", "Position does not belong to this company");
        }
        if (cmd.branchId() != null && !companies.branchExists(companyId, cmd.branchId())) {
            throw ErpException.badRequest("INVALID_BRANCH", "Branch does not belong to this company");
        }
        if (cmd.userId() != null && !cmd.userId().equals(e.getUserId())) {
            if (!members.isActiveMember(companyId, cmd.userId())) {
                throw ErpException.badRequest("INVALID_USER", "The linked account must be an active member of the company");
            }
            if (employees.userLinked(companyId, cmd.userId(), e.getId())) {
                throw ErpException.conflict("USER_ALREADY_LINKED", "This account is already linked to another employee");
            }
        }
        if (cmd.managerId() != null) {
            validateManager(e, cmd.managerId());
        }
        if (cmd.status() == Employee.Status.TERMINATED && cmd.terminationDate() == null) {
            throw ErpException.badRequest("TERMINATION_DATE_REQUIRED", "A terminated employee needs a termination date");
        }
        if (cmd.terminationDate() != null && cmd.hireDate() != null && cmd.terminationDate().isBefore(cmd.hireDate())) {
            throw ErpException.badRequest("INVALID_DATES", "Termination date must not be before the hire date");
        }
        e.updateWork(cmd.toWork());
    }

    private void validateManager(Employee e, UUID managerId) {
        if (managerId.equals(e.getId())) {
            throw ErpException.unprocessable("MANAGER_CYCLE", "An employee cannot report to themselves");
        }
        Set<UUID> seen = new HashSet<>();
        UUID cursor = managerId;
        while (cursor != null && seen.add(cursor)) {
            Employee m = employees.findByIdAndCompanyId(cursor, e.getCompanyId()).orElse(null);
            if (m == null) {
                if (cursor.equals(managerId)) {
                    throw ErpException.badRequest("INVALID_MANAGER", "Manager does not belong to this company");
                }
                break;
            }
            if (m.getId().equals(e.getId())) {
                throw ErpException.unprocessable("MANAGER_CYCLE", "The reporting line would form a cycle");
            }
            cursor = m.getManagerId();
        }
    }

    private void applyPrivate(Employee e, PrivateCommand p) {
        e.updatePrivate(p.gender(), p.dateOfBirth(), p.personalEmail(), p.personalPhone(), p.address(),
                encryptOrNull(p.nationalId()), p.bankName(), encryptOrNull(p.bankAccount()), p.emergencyContactName(),
                p.emergencyContactPhone());
    }

    private String encryptOrNull(String value) {
        return value == null || value.isBlank() ? null : encryptor.encrypt(value.trim());
    }

    private String decryptOrNull(String value) {
        return value == null ? null : encryptor.decrypt(value);
    }

    private EmployeeDetail detail(Employee e, boolean self) {
        boolean canWrite = departmentAccess.canAccess("employee_private:update", e.getDepartmentId());
        boolean canRead = self || canWrite || departmentAccess.canAccess("employee_private:read", e.getDepartmentId());
        PrivateInfo info = canRead ? new PrivateInfo(e.getGender() == null ? null : e.getGender().name(), e.getDateOfBirth(),
                e.getPersonalEmail(), e.getPersonalPhone(), e.getAddress(), decryptOrNull(e.getNationalIdEncrypted()),
                e.getBankName(), decryptOrNull(e.getBankAccountEncrypted()), e.getEmergencyContactName(),
                e.getEmergencyContactPhone()) : null;
        boolean canEdit = departmentAccess.canAccess("employee:update", e.getDepartmentId());
        return new EmployeeDetail(view(e, names(e.getCompanyId(), List.of(e))), info,
                canWrite ? "WRITE" : canRead ? "READ" : "NONE", self, canEdit);
    }

    private boolean isSelf(Employee e) {
        return e.getUserId() != null && e.getUserId().equals(CurrentUser.id());
    }

    private void checkVersion(Employee e, Long version) {
        if (version == null || version.longValue() != e.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The employee was modified by someone else. Reload and try again.");
        }
    }

    private Employee load(UUID id) {
        return employees.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("employee"));
    }

    private record Names(Map<UUID, String> departments, Map<UUID, String> positions, Map<UUID, String> managers) {
    }

    private Names names(UUID companyId, Collection<Employee> list) {
        Map<UUID, String> departments = organization.departments(companyId).stream()
                .collect(Collectors.toMap(OrganizationDirectory.DepartmentSummary::id, OrganizationDirectory.DepartmentSummary::name));
        // HashMaps: lookups below use nullable keys (immutable maps reject null keys)
        Map<UUID, String> positions = new HashMap<>(organization.positionNames(companyId,
                list.stream().map(Employee::getPositionId).filter(Objects::nonNull).collect(Collectors.toSet())));
        Set<UUID> managerIds = list.stream().map(Employee::getManagerId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, String> managers = new HashMap<>();
        if (!managerIds.isEmpty()) {
            employees.findByCompanyIdAndIdIn(companyId, managerIds).forEach(m -> managers.put(m.getId(), m.getFullName()));
        }
        return new Names(departments, positions, managers);
    }

    private static EmployeeView view(Employee e, Names n) {
        return new EmployeeView(e.getId(), e.getCode(), e.getFullName(), e.getWorkEmail(), e.getWorkPhone(), e.getUserId(),
                e.getDepartmentId(), n.departments().get(e.getDepartmentId()), e.getPositionId(), n.positions().get(e.getPositionId()),
                e.getBranchId(), e.getManagerId(), n.managers().get(e.getManagerId()), e.getEmploymentType().name(),
                e.getStatus().name(), e.getHireDate(), e.getTerminationDate(), e.getVersion() == null ? 0 : e.getVersion(),
                e.getCreatedAt(), e.getUpdatedAt());
    }
}
