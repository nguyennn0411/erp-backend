/**
 * Warehouses, stock balances, the append-only stock movement ledger, stock documents (receipt, issue,
 * transfer, adjustment, count), order reservations and fulfillment. Every stock change goes through
 * {@code StockLedger}, which locks the balance row, enforces the negative-stock policy, maintains the
 * moving average cost and records an idempotent movement in the same transaction.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Inventory")
package com.company.erp.modules.inventory;
