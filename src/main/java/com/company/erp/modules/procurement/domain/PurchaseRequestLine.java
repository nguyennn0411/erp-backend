package com.company.erp.modules.procurement.domain;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "purchase_request_lines")
public class PurchaseRequestLine {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "request_id", nullable = false, updatable = false)
    private UUID requestId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private UUID variantId;

    @Column(nullable = false, updatable = false)
    private int quantity;

    @Column(name = "estimated_unit_price", precision = 19, scale = 4, updatable = false)
    private BigDecimal estimatedUnitPrice;

    @Column(name = "supplier_id", updatable = false)
    private UUID supplierId;

    @Column(length = 500, updatable = false)
    private String note;

    protected PurchaseRequestLine() {
    }

    public PurchaseRequestLine(UUID companyId, UUID requestId, UUID variantId, int quantity, BigDecimal estimatedUnitPrice,
            UUID supplierId, String note) {
        this.companyId = companyId;
        this.requestId = requestId;
        this.variantId = variantId;
        this.quantity = quantity;
        this.estimatedUnitPrice = estimatedUnitPrice;
        this.supplierId = supplierId;
        this.note = note == null || note.isBlank() ? null : note.trim();
    }

    public UUID getId() { return id; }
    public UUID getRequestId() { return requestId; }
    public UUID getVariantId() { return variantId; }
    public int getQuantity() { return quantity; }
    public BigDecimal getEstimatedUnitPrice() { return estimatedUnitPrice; }
    public UUID getSupplierId() { return supplierId; }
    public String getNote() { return note; }
}
