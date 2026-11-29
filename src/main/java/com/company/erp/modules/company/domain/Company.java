package com.company.erp.modules.company.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "companies")
public class Company extends BaseEntity {

    public enum Status { ACTIVE, SUSPENDED, ARCHIVED }

    @Column(nullable = false, length = 50)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "legal_name", length = 255)
    private String legalName;

    @Column(name = "tax_code", length = 50)
    private String taxCode;

    @Column(length = 320)
    private String email;

    @Column(length = 50)
    private String phone;

    @Column(length = 255)
    private String website;

    @Column(length = 500)
    private String address;

    @Column(name = "base_currency", nullable = false, length = 3)
    private String baseCurrency = "VND";

    @Column(nullable = false, length = 64)
    private String timezone = "Asia/Ho_Chi_Minh";

    @Column(name = "default_locale", nullable = false, length = 10)
    private String defaultLocale = "vi";

    @Column(name = "fiscal_year_start_month", nullable = false)
    private short fiscalYearStartMonth = 1;

    @Column(name = "require_mfa", nullable = false)
    private boolean requireMfa;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(name = "created_by")
    private UUID createdBy;

    protected Company() {
    }

    public Company(String code, String name, UUID createdBy) {
        this.code = code.trim().toUpperCase();
        this.name = name.trim();
        this.createdBy = createdBy;
    }

    public record Profile(String name, String legalName, String taxCode, String email, String phone, String website,
            String address, String baseCurrency, String timezone, String defaultLocale, Short fiscalYearStartMonth,
            Boolean requireMfa) {
    }

    public void updateProfile(Profile p) {
        this.name = p.name().trim();
        this.legalName = blankToNull(p.legalName());
        this.taxCode = blankToNull(p.taxCode());
        this.email = blankToNull(p.email());
        this.phone = blankToNull(p.phone());
        this.website = blankToNull(p.website());
        this.address = blankToNull(p.address());
        if (p.baseCurrency() != null) this.baseCurrency = p.baseCurrency().toUpperCase();
        if (p.timezone() != null) this.timezone = p.timezone();
        if (p.defaultLocale() != null) this.defaultLocale = p.defaultLocale();
        if (p.fiscalYearStartMonth() != null) this.fiscalYearStartMonth = p.fiscalYearStartMonth();
        if (p.requireMfa() != null) this.requireMfa = p.requireMfa();
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public String getCode() { return code; }
    public String getName() { return name; }
    public String getLegalName() { return legalName; }
    public String getTaxCode() { return taxCode; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public String getWebsite() { return website; }
    public String getAddress() { return address; }
    public String getBaseCurrency() { return baseCurrency; }
    public String getTimezone() { return timezone; }
    public String getDefaultLocale() { return defaultLocale; }
    public short getFiscalYearStartMonth() { return fiscalYearStartMonth; }
    public boolean isRequireMfa() { return requireMfa; }
    public Status getStatus() { return status; }
    public UUID getCreatedBy() { return createdBy; }
}
