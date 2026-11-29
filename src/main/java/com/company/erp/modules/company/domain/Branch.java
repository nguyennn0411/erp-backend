package com.company.erp.modules.company.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "branches")
public class Branch extends BaseEntity {

    public enum Status { ACTIVE, INACTIVE }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 50)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 500)
    private String address;

    @Column(length = 50)
    private String phone;

    @Column(length = 320)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    protected Branch() {
    }

    public Branch(UUID companyId, String code, String name) {
        this.companyId = companyId;
        this.code = code.trim().toUpperCase();
        this.name = name.trim();
    }

    public void update(String code, String name, String address, String phone, String email, Status status) {
        this.code = code.trim().toUpperCase();
        this.name = name.trim();
        this.address = address;
        this.phone = phone;
        this.email = email;
        if (status != null) this.status = status;
    }

    public UUID getCompanyId() { return companyId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getAddress() { return address; }
    public String getPhone() { return phone; }
    public String getEmail() { return email; }
    public Status getStatus() { return status; }
}
