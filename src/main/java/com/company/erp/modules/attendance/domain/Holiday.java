package com.company.erp.modules.attendance.domain;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "holidays")
public class Holiday extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "holiday_date", nullable = false)
    private LocalDate date;

    @Column(nullable = false, length = 200)
    private String name;

    protected Holiday() {
    }

    public Holiday(UUID companyId, LocalDate date, String name) {
        this.companyId = companyId;
        this.date = date;
        this.name = name.trim();
    }

    public UUID getCompanyId() { return companyId; }
    public LocalDate getDate() { return date; }
    public String getName() { return name; }
}
