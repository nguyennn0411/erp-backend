package com.company.erp.modules.employees.api;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.employees.application.EmployeeService;
import com.company.erp.modules.employees.application.EmployeeService.EmployeeDetail;
import com.company.erp.modules.employees.application.EmployeeService.EmployeeView;
import com.company.erp.modules.employees.application.EmployeeService.OrgChart;
import com.company.erp.modules.employees.domain.Employee;
import com.company.erp.shared.export.Csv;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Employees")
class EmployeeController {

    private static final Map<String, String> SORTS = Map.of("code", "code", "fullName", "fullName", "status", "status",
            "hireDate", "hireDate", "createdAt", "createdAt");

    record WorkRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,50}") String code,
            @NotBlank @Size(max = 200) String fullName,
            @Email @Size(max = 320) String workEmail,
            @Size(max = 50) String workPhone,
            UUID userId, UUID departmentId, UUID positionId, UUID branchId, UUID managerId,
            Employee.EmploymentType employmentType, Employee.Status status,
            @NotNull LocalDate hireDate, LocalDate terminationDate, Long version) {
        EmployeeService.WorkCommand toCommand() {
            return new EmployeeService.WorkCommand(code, fullName, workEmail, workPhone, userId, departmentId, positionId, branchId,
                    managerId, employmentType, status, hireDate, terminationDate, version);
        }
    }

    record PrivateRequest(
            Employee.Gender gender,
            @Past LocalDate dateOfBirth,
            @Email @Size(max = 320) String personalEmail,
            @Size(max = 50) String personalPhone,
            @Size(max = 500) String address,
            @Pattern(regexp = "[0-9A-Za-z]{6,20}") String nationalId,
            @Size(max = 200) String bankName,
            @Pattern(regexp = "[0-9]{4,30}") String bankAccount,
            @Size(max = 200) String emergencyContactName,
            @Size(max = 50) String emergencyContactPhone) {
        EmployeeService.PrivateCommand toCommand() {
            return new EmployeeService.PrivateCommand(gender, dateOfBirth, personalEmail, personalPhone, address,
                    nationalId == null || nationalId.isBlank() ? null : nationalId, bankName,
                    bankAccount == null || bankAccount.isBlank() ? null : bankAccount, emergencyContactName, emergencyContactPhone);
        }
    }

    record CreateRequest(@NotNull @Valid WorkRequest work, @Valid PrivateRequest privateInfo) {
    }

    record UpdatePrivateRequest(@NotNull @Valid PrivateRequest privateInfo, @NotNull Long version) {
    }

    record ContactRequest(@Email @Size(max = 320) String personalEmail, @Size(max = 50) String personalPhone,
            @Size(max = 500) String address, @Size(max = 200) String emergencyContactName,
            @Size(max = 50) String emergencyContactPhone, @NotNull Long version) {
    }

    private final EmployeeService service;

    EmployeeController(EmployeeService service) {
        this.service = service;
    }

    @GetMapping("/employees")
    PageResponse<EmployeeView> list(@RequestParam(required = false) String q, @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) Employee.Status status, @RequestParam(required = false) Employee.EmploymentType type,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return service.list(q, departmentId, status, type, PageQuery.of(page, size, sort, SORTS, Sort.by("code")));
    }

    @GetMapping("/employees/export")
    ResponseEntity<byte[]> export(@RequestParam(required = false) String q, @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) Employee.Status status) {
        return Csv.download(service.exportCsv(q, departmentId, status), "employees-" + LocalDate.now() + ".csv");
    }

    @GetMapping("/employees/{id}")
    EmployeeDetail get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/employees")
    @ResponseStatus(HttpStatus.CREATED)
    EmployeeDetail create(@Valid @RequestBody CreateRequest r) {
        return service.create(r.work().toCommand(), r.privateInfo() == null ? null : r.privateInfo().toCommand());
    }

    @PutMapping("/employees/{id}")
    EmployeeDetail update(@PathVariable UUID id, @Valid @RequestBody WorkRequest r) {
        return service.update(id, r.toCommand());
    }

    @PutMapping("/employees/{id}/private")
    EmployeeDetail updatePrivate(@PathVariable UUID id, @Valid @RequestBody UpdatePrivateRequest r) {
        return service.updatePrivate(id, r.privateInfo().toCommand(), r.version());
    }

    @DeleteMapping("/employees/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    @GetMapping("/me/employee")
    EmployeeDetail me() {
        return service.me();
    }

    @PutMapping("/me/employee/contact")
    EmployeeDetail updateMyContact(@Valid @RequestBody ContactRequest r) {
        return service.updateMyContact(new EmployeeService.ContactCommand(r.personalEmail(), r.personalPhone(), r.address(),
                r.emergencyContactName(), r.emergencyContactPhone()), r.version());
    }

    @GetMapping("/org-chart")
    OrgChart orgChart() {
        return service.orgChart();
    }
}
