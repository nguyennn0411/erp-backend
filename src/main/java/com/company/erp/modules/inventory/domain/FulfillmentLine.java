package com.company.erp.modules.inventory.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "fulfillment_lines")
public class FulfillmentLine {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "fulfillment_id", nullable = false, updatable = false)
    private UUID fulfillmentId;

    @Column(name = "order_item_id", nullable = false, updatable = false)
    private UUID orderItemId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private UUID variantId;

    @Column(nullable = false, updatable = false)
    private int quantity;

    protected FulfillmentLine() {
    }

    public FulfillmentLine(UUID companyId, UUID fulfillmentId, UUID orderItemId, UUID variantId, int quantity) {
        this.companyId = companyId;
        this.fulfillmentId = fulfillmentId;
        this.orderItemId = orderItemId;
        this.variantId = variantId;
        this.quantity = quantity;
    }

    public UUID getId() { return id; }
    public UUID getFulfillmentId() { return fulfillmentId; }
    public UUID getOrderItemId() { return orderItemId; }
    public UUID getVariantId() { return variantId; }
    public int getQuantity() { return quantity; }
}
