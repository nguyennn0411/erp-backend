package com.company.erp.modules.inventory.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

/**
 * Stock of one variant in one warehouse. Only {@code StockLedger} mutates it, while holding a row lock.
 * Valuation: moving weighted average cost in the company base currency (4 decimals, HALF_UP).
 */
@Entity
@Table(name = "inventory_balances")
public class InventoryBalance extends BaseEntity {

    public static final int COST_SCALE = 4;

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "warehouse_id", nullable = false, updatable = false)
    private UUID warehouseId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private UUID variantId;

    @Column(name = "on_hand", nullable = false)
    private int onHand;

    @Column(nullable = false)
    private int reserved;

    @Column(name = "avg_cost", nullable = false, precision = 19, scale = 4)
    private BigDecimal avgCost = BigDecimal.ZERO.setScale(COST_SCALE);

    @Column(name = "reorder_point")
    private Integer reorderPoint;

    protected InventoryBalance() {
    }

    public InventoryBalance(UUID companyId, UUID warehouseId, UUID variantId) {
        this.companyId = companyId;
        this.warehouseId = warehouseId;
        this.variantId = variantId;
    }

    /** Inbound units valued at {@code unitCost}; average re-weighted over the positive stock. */
    public void receive(int quantity, BigDecimal unitCost) {
        if (quantity <= 0) throw new IllegalArgumentException("quantity");
        BigDecimal cost = unitCost.setScale(COST_SCALE, RoundingMode.HALF_UP);
        if (onHand <= 0) {
            avgCost = cost;
        } else {
            BigDecimal total = avgCost.multiply(BigDecimal.valueOf(onHand)).add(cost.multiply(BigDecimal.valueOf(quantity)));
            avgCost = total.divide(BigDecimal.valueOf((long) onHand + quantity), COST_SCALE, RoundingMode.HALF_UP);
        }
        onHand += quantity;
    }

    /** Outbound units, valued at the current average (returned). */
    public BigDecimal issue(int quantity) {
        if (quantity <= 0) throw new IllegalArgumentException("quantity");
        onHand -= quantity;
        return avgCost;
    }

    public void reserve(int quantity) {
        reserved += quantity;
    }

    public void unreserve(int quantity) {
        reserved = Math.max(0, reserved - quantity);
    }

    public void setReorderPoint(Integer reorderPoint) {
        this.reorderPoint = reorderPoint;
    }

    public int available() { return onHand - reserved; }
    public UUID getCompanyId() { return companyId; }
    public UUID getWarehouseId() { return warehouseId; }
    public UUID getVariantId() { return variantId; }
    public int getOnHand() { return onHand; }
    public int getReserved() { return reserved; }
    public BigDecimal getAvgCost() { return avgCost; }
    public Integer getReorderPoint() { return reorderPoint; }
}
