package com.company.erp.modules.inventory;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Public API of the inventory module for other modules (procurement). System calls with an explicit
 * company; the caller performs authorization. Must run inside the caller's transaction.
 */
public interface InventoryLedger {

    Optional<WarehouseRef> warehouse(UUID companyId, UUID warehouseId);

    Map<UUID, WarehouseRef> warehouses(UUID companyId, Collection<UUID> warehouseIds);

    /**
     * Posts a goods receipt. Idempotent on {@code requestKey}: replaying the same key returns the document
     * that was posted the first time ({@link PostedDocument#replay()} = true) and changes nothing.
     */
    PostedDocument receive(UUID companyId, UUID actorId, UUID warehouseId, String requestKey, UUID purchaseOrderId, String reason,
            List<ReceiptLine> lines);

    /** unitCost is in the company base currency. */
    record ReceiptLine(UUID variantId, int quantity, BigDecimal unitCost) {
    }

    record PostedDocument(UUID id, String number, boolean replay) {
    }

    record WarehouseRef(UUID id, String code, String name, boolean active) {
    }
}
