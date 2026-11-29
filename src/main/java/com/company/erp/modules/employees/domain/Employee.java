package com.company.erp.modules.employees.domain;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/**
 * HR profile. Public (directory) fields are visible with {@code employee:read}; private fields need
 * {@code employee_private:read} (or being the employee). National id and bank account are stored encrypted.
 */
@Entity
@Table(name = "employees")
public class Employee extends BaseEntity {

    public enum EmploymentType { FULL_TIME, PART_TIME, CONTRACT, INTERN }

    public enum Status { PROBATION, ACTIVE, ON_LEAVE, TERMINATED }

    public enum Gender { MALE, FEMALE, OTHER }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 50)
    private String code;

    @Column(name = "full_name", nullable = false, length = 200)
    private String fullName;

    @Column(name = "work_email", length = 320)
    private String workEmail;

    @Column(name = "work_phone", length = 50)
    private String workPhone;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "department_id")
    private UUID departmentId;

    @Column(name = "position_id")
    private UUID positionId;

    @Column(name = "branch_id")
    private UUID branchId;

    @Column(name = "manager_id")
    private UUID managerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "employment_type", nullable = false, length = 20)
    private EmploymentType employmentType = EmploymentType.FULL_TIME;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(name = "hire_date", nullable = false)
    private LocalDate hireDate;

    @Column(name = "termination_date")
    private LocalDate terminationDate;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Gender gender;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Column(name = "personal_email", length = 320)
    private String personalEmail;

    @Column(name = "personal_phone", length = 50)
    private String personalPhone;

    @Column(length = 500)
    private String address;

    @Column(name = "national_id_enc", length = 512)
    private String nationalIdEncrypted;

    @Column(name = "bank_name", length = 200)
    private String bankName;

    @Column(name = "bank_account_enc", length = 512)
    private String bankAccountEncrypted;

    @Column(name = "emergency_contact_name", length = 200)
    private String emergencyContactName;

    @Column(name = "emergency_contact_phone", length = 50)
    private String emergencyContactPhone;

    protected Employee() {
    }

    public Employee(UUID companyId) {
        this.companyId = companyId;
    }

    public record Work(String code, String fullName, String workEmail, String workPhone, UUID userId, UUID departmentId,
            UUID positionId, UUID branchId, UUID managerId, EmploymentType employmentType, Status status, LocalDate hireDate,
            LocalDate terminationDate) {
    }

    public void updateWork(Work w) {
        this.code = w.code().trim().toUpperCase();
        this.fullName = w.fullName().trim();
        this.workEmail = blank(w.workEmail());
        this.workPhone = blank(w.workPhone());
        this.userId = w.userId();
        this.departmentId = w.departmentId();
        this.positionId = w.positionId();
        this.branchId = w.branchId();
        this.managerId = w.managerId();
        if (w.employmentType() != null) this.employmentType = w.employmentType();
        if (w.status() != null) this.status = w.status();
        this.hireDate = w.hireDate();
        this.terminationDate = w.terminationDate();
    }

    public void updatePrivate(Gender gender, LocalDate dateOfBirth, String personalEmail, String personalPhone, String address,
            String nationalIdEncrypted, String bankName, String bankAccountEncrypted, String emergencyContactName,
            String emergencyContactPhone) {
        this.gender = gender;
        this.dateOfBirth = dateOfBirth;
        updateContact(personalEmail, personalPhone, address, emergencyContactName, emergencyContactPhone);
        this.nationalIdEncrypted = nationalIdEncrypted;
        this.bankName = blank(bankName);
        this.bankAccountEncrypted = bankAccountEncrypted;
    }

    /** Self-service subset of the private profile. */
    public void updateContact(String personalEmail, String personalPhone, String address, String emergencyContactName,
            String emergencyContactPhone) {
        this.personalEmail = blank(personalEmail);
        this.personalPhone = blank(personalPhone);
        this.address = blank(address);
        this.emergencyContactName = blank(emergencyContactName);
        this.emergencyContactPhone = blank(emergencyContactPhone);
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public boolean isTerminated() { return status == Status.TERMINATED; }

    public UUID getCompanyId() { return companyId; }
    public String getCode() { return code; }
    public String getFullName() { return fullName; }
    public String getWorkEmail() { return workEmail; }
    public String getWorkPhone() { return workPhone; }
    public UUID getUserId() { return userId; }
    public UUID getDepartmentId() { return departmentId; }
    public UUID getPositionId() { return positionId; }
    public UUID getBranchId() { return branchId; }
    public UUID getManagerId() { return managerId; }
    public EmploymentType getEmploymentType() { return employmentType; }
    public Status getStatus() { return status; }
    public LocalDate getHireDate() { return hireDate; }
    public LocalDate getTerminationDate() { return terminationDate; }
    public Gender getGender() { return gender; }
    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public String getPersonalEmail() { return personalEmail; }
    public String getPersonalPhone() { return personalPhone; }
    public String getAddress() { return address; }
    public String getNationalIdEncrypted() { return nationalIdEncrypted; }
    public String getBankName() { return bankName; }
    public String getBankAccountEncrypted() { return bankAccountEncrypted; }
    public String getEmergencyContactName() { return emergencyContactName; }
    public String getEmergencyContactPhone() { return emergencyContactPhone; }
}
