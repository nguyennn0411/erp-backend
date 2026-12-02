package com.company.erp.modules.procurement.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** Supplier mapping: what a supplier sells us for a variant, at which price / lead time. */
@Entity
@Table(name = "supplier_products")
public class SupplierProduct extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "supplier_id", nullable = false, updatable = false)
    private UUID supplierId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private UUID variantId;

    @Column(name = "supplier_sku", length = 100)
    private String supplierSku;

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 4)
    private BigDecimal unitPrice;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "lead_time_days")
    private Integer leadTimeDays;

    @Column(name = "min_order_qty", nullable = false)
    private int minOrderQty = 1;

    protected SupplierProduct() {
    }

    public SupplierProduct(UUID companyId, UUID supplierId, UUID variantId) {
        this.companyId = companyId;
        this.supplierId = supplierId;
        this.variantId = variantId;
    }

    public void apply(String supplierSku, BigDecimal unitPrice, String currency, Integer leadTimeDays, int minOrderQty) {
        this.supplierSku = supplierSku == null || supplierSku.isBlank() ? null : supplierSku.trim();
        this.unitPrice = unitPrice.setScale(4, RoundingMode.HALF_UP);
        this.currency = currency.trim().toUpperCase();
        this.leadTimeDays = leadTimeDays;
        this.minOrderQty = Math.max(1, minOrderQty);
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getSupplierId() { return supplierId; }
    public UUID getVariantId() { return variantId; }
    public String getSupplierSku() { return supplierSku; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public String getCurrency() { return currency; }
    public Integer getLeadTimeDays() { return leadTimeDays; }
    public int getMinOrderQty() { return minOrderQty; }
}
