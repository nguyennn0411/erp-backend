package com.company.erp.modules.products.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** Sellable item of the internal catalog; SKU is the cross-store matching key (unique per company). */
@Entity
@Table(name = "product_variants")
public class ProductVariant extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(length = 255)
    private String sku;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(length = 255)
    private String barcode;

    @Column(nullable = false, length = 20)
    private String unit = "pcs";

    protected ProductVariant() {
    }

    public ProductVariant(UUID companyId, UUID productId, String sku, String title, String barcode) {
        this.companyId = companyId;
        this.productId = productId;
        this.sku = sku == null || sku.isBlank() ? null : sku.trim();
        this.title = title == null || title.isBlank() ? "Default" : title.trim();
        this.barcode = barcode == null || barcode.isBlank() ? null : barcode.trim();
    }

    /** Internal edit (SKU management). SKU uniqueness is checked by the service and enforced by the database. */
    public void update(String sku, String title, String barcode, String unit) {
        this.sku = sku == null || sku.isBlank() ? null : sku.trim();
        this.title = title == null || title.isBlank() ? "Default" : title.trim();
        this.barcode = barcode == null || barcode.isBlank() ? null : barcode.trim();
        if (unit != null && !unit.isBlank()) this.unit = unit.trim();
    }

    public void fillMissing(String barcode) {
        if (this.barcode == null && barcode != null && !barcode.isBlank()) this.barcode = barcode.trim();
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getProductId() { return productId; }
    public String getSku() { return sku; }
    public String getTitle() { return title; }
    public String getBarcode() { return barcode; }
    public String getUnit() { return unit; }
}
