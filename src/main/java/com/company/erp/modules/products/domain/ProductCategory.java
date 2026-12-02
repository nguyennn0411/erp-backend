package com.company.erp.modules.products.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "product_categories")
public class ProductCategory extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(name = "parent_id")
    private UUID parentId;

    protected ProductCategory() {
    }

    public ProductCategory(UUID companyId, String name, UUID parentId) {
        this.companyId = companyId;
        update(name, parentId);
    }

    public void update(String name, UUID parentId) {
        this.name = name.trim();
        this.parentId = parentId;
    }

    public UUID getCompanyId() { return companyId; }
    public String getName() { return name; }
    public UUID getParentId() { return parentId; }
}
