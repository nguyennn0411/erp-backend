/**
 * Suppliers (profiles, price lists, reviews) and the purchasing workflow:
 * Purchase Request → Approval → Purchase Order → Receiving (into inventory) → Payment Tracking → Completion.
 * Every stage is audited. Receiving goes through the inventory module's {@code InventoryLedger}.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Procurement")
package com.company.erp.modules.procurement;
