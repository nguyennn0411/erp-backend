package com.company.erp.modules.customers.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** CRM customer (ERP-owned). One record per person per company, linked to every store where they buy. */
@Entity
@Table(name = "customers")
public class Customer extends BaseEntity {

    public enum Source { INTERNAL, SHOPIFY }

    public enum Status { ACTIVE, INACTIVE, REDACTED }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "full_name", nullable = false, length = 300)
    private String fullName;

    @Column(length = 320)
    private String email;

    @Column(length = 50)
    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private Source source;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(length = 5000)
    private String notes;

    protected Customer() {
    }

    public Customer(UUID companyId, String fullName, String email, String phone, Source source) {
        this.companyId = companyId;
        this.source = source;
        this.fullName = fullName == null || fullName.isBlank() ? "(no name)" : fullName.trim();
        this.email = normalizeEmail(email);
        this.phone = blank(phone);
    }

    public void update(String fullName, String email, String phone, String notes, Status status) {
        this.fullName = fullName.trim();
        this.email = normalizeEmail(email);
        this.phone = blank(phone);
        this.notes = blank(notes);
        if (status != null && status != Status.REDACTED) this.status = status;
    }

    /** Sync never overwrites ERP-maintained values; it only fills gaps. */
    public void fillFromStore(String fullName, String email, String phone) {
        if (status == Status.REDACTED) return;
        if ((this.fullName == null || this.fullName.equals("(no name)")) && fullName != null && !fullName.isBlank()) {
            this.fullName = fullName.trim();
        }
        if (this.email == null) this.email = normalizeEmail(email);
        if (this.phone == null) this.phone = blank(phone);
    }

    public void redact() {
        this.fullName = "Khách hàng đã xóa dữ liệu";
        this.email = null;
        this.phone = null;
        this.notes = null;
        this.status = Status.REDACTED;
    }

    public static String normalizeEmail(String email) {
        return email == null || email.isBlank() ? null : email.trim().toLowerCase();
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public UUID getCompanyId() { return companyId; }
    public String getFullName() { return fullName; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public Source getSource() { return source; }
    public Status getStatus() { return status; }
    public String getNotes() { return notes; }
}
