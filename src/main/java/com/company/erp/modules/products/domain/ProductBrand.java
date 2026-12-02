package com.company.erp.modules.products.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "product_brands")
public class ProductBrand extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 150)
    private String name;

    protected ProductBrand() {
    }

    public ProductBrand(UUID companyId, String name) {
        this.companyId = companyId;
        rename(name);
    }

    public void rename(String name) {
        this.name = name.trim();
    }

    public UUID getCompanyId() { return companyId; }
    public String getName() { return name; }
}
