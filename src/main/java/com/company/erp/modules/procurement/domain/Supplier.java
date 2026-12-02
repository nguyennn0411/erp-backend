package com.company.erp.modules.procurement.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "suppliers")
public class Supplier extends BaseEntity {

    public enum Status { ACTIVE, INACTIVE }

    public record Profile(String code, String name, String taxCode, String email, String phone, String address, String contactName,
            int paymentTermsDays, String currency, Status status, String notes) {
    }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 30)
    private String code;

    @Column(nullable = false, length = 255)
    private String name;

    @Column(name = "tax_code", length = 50)
    private String taxCode;

    @Column(length = 320)
    private String email;

    @Column(length = 50)
    private String phone;

    @Column(length = 500)
    private String address;

    @Column(name = "contact_name", length = 200)
    private String contactName;

    @Column(name = "payment_terms_days", nullable = false)
    private int paymentTermsDays;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(length = 2000)
    private String notes;

    protected Supplier() {
    }

    public Supplier(UUID companyId, Profile p) {
        this.companyId = companyId;
        apply(p);
    }

    public void apply(Profile p) {
        this.code = p.code().trim().toUpperCase();
        this.name = p.name().trim();
        this.taxCode = blank(p.taxCode());
        this.email = p.email() == null || p.email().isBlank() ? null : p.email().trim().toLowerCase();
        this.phone = blank(p.phone());
        this.address = blank(p.address());
        this.contactName = blank(p.contactName());
        this.paymentTermsDays = p.paymentTermsDays();
        this.currency = p.currency().trim().toUpperCase();
        if (p.status() != null) this.status = p.status();
        this.notes = blank(p.notes());
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public boolean isActive() { return status == Status.ACTIVE; }
    public UUID getCompanyId() { return companyId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getTaxCode() { return taxCode; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public String getAddress() { return address; }
    public String getContactName() { return contactName; }
    public int getPaymentTermsDays() { return paymentTermsDays; }
    public String getCurrency() { return currency; }
    public Status getStatus() { return status; }
    public String getNotes() { return notes; }
}
