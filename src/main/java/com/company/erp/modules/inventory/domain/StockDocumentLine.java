package com.company.erp.modules.inventory.domain;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Line of a stock document. quantity: units moved (RECEIPT / ISSUE / TRANSFER, positive), signed delta
 * (ADJUSTMENT) or counted units (COUNT, with expectedQuantity snapshotted when the count was opened).
 */
@Entity
@Table(name = "stock_document_lines")
public class StockDocumentLine {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "document_id", nullable = false, updatable = false)
    private UUID documentId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private UUID variantId;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "expected_quantity")
    private Integer expectedQuantity;

    @Column(name = "unit_cost", precision = 19, scale = 4)
    private BigDecimal unitCost;

    @Column(length = 500)
    private String note;

    protected StockDocumentLine() {
    }

    public StockDocumentLine(UUID companyId, UUID documentId, UUID variantId, int quantity, Integer expectedQuantity,
            BigDecimal unitCost, String note) {
        this.companyId = companyId;
        this.documentId = documentId;
        this.variantId = variantId;
        this.quantity = quantity;
        this.expectedQuantity = expectedQuantity;
        this.unitCost = unitCost;
        this.note = note == null || note.isBlank() ? null : note.trim();
    }

    public void count(int counted, String note) {
        this.quantity = counted;
        if (note != null) this.note = note.isBlank() ? null : note.trim();
    }

    public void setUnitCost(BigDecimal unitCost) {
        this.unitCost = unitCost;
    }

    public UUID getId() { return id; }
    public UUID getCompanyId() { return companyId; }
    public UUID getDocumentId() { return documentId; }
    public UUID getVariantId() { return variantId; }
    public int getQuantity() { return quantity; }
    public Integer getExpectedQuantity() { return expectedQuantity; }
    public BigDecimal getUnitCost() { return unitCost; }
    public String getNote() { return note; }
}
