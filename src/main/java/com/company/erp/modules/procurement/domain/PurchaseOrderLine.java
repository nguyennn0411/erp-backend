package com.company.erp.modules.procurement.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.company.erp.shared.exceptions.ErpException;

@Entity
@Table(name = "purchase_order_lines")
public class PurchaseOrderLine {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private UUID variantId;

    @Column(nullable = false, updatable = false)
    private int quantity;

    @Column(name = "received_quantity", nullable = false)
    private int receivedQuantity;

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal unitPrice;

    /** quantity × unit price, rounded HALF_UP to 2 decimals (the order total is the sum of line totals). */
    @Column(name = "line_total", nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal lineTotal;

    protected PurchaseOrderLine() {
    }

    public PurchaseOrderLine(UUID companyId, UUID orderId, UUID variantId, int quantity, BigDecimal unitPrice) {
        this.companyId = companyId;
        this.orderId = orderId;
        this.variantId = variantId;
        this.quantity = quantity;
        this.unitPrice = unitPrice.setScale(4, RoundingMode.HALF_UP);
        this.lineTotal = this.unitPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
    }

    public void receive(int units) {
        if (units <= 0) throw ErpException.badRequest("INVALID_QUANTITY", "Quantity must be positive");
        if (receivedQuantity + units > quantity) {
            throw ErpException.unprocessable("OVER_RECEIPT", "Only " + remaining() + " unit(s) left to receive on this line");
        }
        receivedQuantity += units;
    }

    public int remaining() { return quantity - receivedQuantity; }
    public UUID getId() { return id; }
    public UUID getOrderId() { return orderId; }
    public UUID getVariantId() { return variantId; }
    public int getQuantity() { return quantity; }
    public int getReceivedQuantity() { return receivedQuantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getLineTotal() { return lineTotal; }
}
