package com.company.erp.modules.sales;

import java.util.UUID;

/** Public API of the sales module: shipment recording (inventory module) advances the order's processing stage. */
public interface OrderWorkflow {

    /** {@code complete}: every unit of the order has shipped. */
    void shipmentRecorded(UUID companyId, UUID orderId, boolean complete);
}
