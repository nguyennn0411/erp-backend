package com.company.erp.modules.inventory.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/** Units of an order line held in a warehouse until fulfilled (CONSUMED) or released. */
@Entity
@Table(name = "stock_reservations")
public class StockReservation extends BaseEntity {

    public enum Status { ACTIVE, RELEASED, CONSUMED }

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "warehouse_id", nullable = false, updatable = false)
    private UUID warehouseId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private UUID variantId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "order_item_id", nullable = false, updatable = false)
    private UUID orderItemId;

    @Column(nullable = false)
    private int quantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    protected StockReservation() {
    }

    public StockReservation(UUID companyId, UUID warehouseId, UUID variantId, UUID orderId, UUID orderItemId, int quantity,
            UUID createdBy) {
        this.companyId = companyId;
        this.warehouseId = warehouseId;
        this.variantId = variantId;
        this.orderId = orderId;
        this.orderItemId = orderItemId;
        this.quantity = quantity;
        this.createdBy = createdBy;
    }

    /** Consumes {@code units}; returns how many were actually held. Fully used reservations become CONSUMED. */
    public int consume(int units) {
        int used = Math.min(units, quantity);
        quantity -= used;
        if (quantity == 0) {
            quantity = used; // keep the historic size on the closed row (CHECK quantity > 0)
            status = Status.CONSUMED;
        }
        return used;
    }

    public void release() {
        status = Status.RELEASED;
    }

    public boolean isActive() { return status == Status.ACTIVE; }
    public UUID getCompanyId() { return companyId; }
    public UUID getWarehouseId() { return warehouseId; }
    public UUID getVariantId() { return variantId; }
    public UUID getOrderId() { return orderId; }
    public UUID getOrderItemId() { return orderItemId; }
    public int getQuantity() { return quantity; }
    public Status getStatus() { return status; }
}
