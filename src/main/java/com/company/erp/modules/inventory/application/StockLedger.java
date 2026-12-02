package com.company.erp.modules.inventory.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.inventory.domain.InventoryBalance;
import com.company.erp.modules.inventory.domain.StockMovement;
import com.company.erp.modules.inventory.domain.Warehouse;
import com.company.erp.modules.inventory.repository.InventoryBalanceRepository;
import com.company.erp.modules.inventory.repository.StockMovementRepository;
import com.company.erp.shared.exceptions.ErpException;

/**
 * The only writer of stock balances. Each call, inside the caller's transaction:
 * <ol>
 * <li>skips if a movement with the same idempotency key was already posted (no double posting);</li>
 * <li>locks the (warehouse, variant) balance row ({@code SELECT ... FOR UPDATE}, created first if missing);</li>
 * <li>applies the change, enforcing the warehouse's negative-stock policy against on-hand AND reservations;</li>
 * <li>appends the movement with on-hand / average cost after the change.</li>
 * </ol>
 * The unique key on {@code stock_movements(company_id, idempotency_key)} is the database backstop for races.
 */
@Component
class StockLedger {

    record Result(boolean applied, int onHandAfter, BigDecimal unitCost) {
    }

    private final InventoryBalanceRepository balances;
    private final StockMovementRepository movements;
    private final Clock clock;
    private final EntityManager em;

    StockLedger(InventoryBalanceRepository balances, StockMovementRepository movements, Clock clock, EntityManager em) {
        this.em = em;
        this.balances = balances;
        this.movements = movements;
        this.clock = clock;
    }

    /** Inbound units at {@code unitCost} (base currency). A null cost keeps the current average. */
    @Transactional(propagation = Propagation.MANDATORY)
    Result inbound(Warehouse wh, UUID variantId, int quantity, BigDecimal unitCost, StockMovement.Type type, UUID documentId,
            String key, UUID actor) {
        if (quantity <= 0) throw ErpException.badRequest("INVALID_QUANTITY", "Quantity must be positive");
        if (movements.existsByCompanyIdAndIdempotencyKey(wh.getCompanyId(), key)) return new Result(false, 0, null);
        InventoryBalance b = lock(wh, variantId);
        BigDecimal cost = unitCost == null ? b.getAvgCost() : unitCost;
        if (cost.signum() < 0) throw ErpException.badRequest("INVALID_COST", "Unit cost cannot be negative");
        b.receive(quantity, cost);
        balances.save(b);
        record(wh, variantId, documentId, type, quantity, cost, b, key, actor);
        return new Result(true, b.getOnHand(), cost);
    }

    /**
     * Outbound units valued at the moving average. {@code fromReservation} units of the quantity were held for
     * this movement (they are released from {@code reserved} first, so they do not count against availability).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Result outbound(Warehouse wh, UUID variantId, int quantity, int fromReservation, StockMovement.Type type, UUID documentId,
            String key, UUID actor) {
        return outbound(wh, variantId, quantity, fromReservation, type, documentId, key, actor, false);
    }

    /**
     * {@code physicalCount}: a posted stock count is the physical truth, so it may cut into reserved units; it can
     * still never take on-hand below zero unless the warehouse allows negative stock.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Result outbound(Warehouse wh, UUID variantId, int quantity, int fromReservation, StockMovement.Type type, UUID documentId,
            String key, UUID actor, boolean physicalCount) {
        if (quantity <= 0) throw ErpException.badRequest("INVALID_QUANTITY", "Quantity must be positive");
        if (movements.existsByCompanyIdAndIdempotencyKey(wh.getCompanyId(), key)) return new Result(false, 0, null);
        InventoryBalance b = lock(wh, variantId);
        if (fromReservation > 0) b.unreserve(fromReservation);
        int limit = physicalCount ? b.getOnHand() : b.available();
        if (!wh.isAllowNegative() && quantity > limit) {
            throw ErpException.unprocessable("INSUFFICIENT_STOCK",
                    "Not enough stock in " + wh.getCode() + ": available " + b.available() + ", requested " + quantity);
        }
        BigDecimal cost = b.issue(quantity);
        balances.save(b);
        record(wh, variantId, documentId, type, -quantity, cost, b, key, actor);
        return new Result(true, b.getOnHand(), cost);
    }

    /** Holds units for an order line; never allowed beyond availability (regardless of the negative policy). */
    @Transactional(propagation = Propagation.MANDATORY)
    void reserve(Warehouse wh, UUID variantId, int quantity) {
        InventoryBalance b = lock(wh, variantId);
        if (quantity > b.available()) {
            throw ErpException.unprocessable("INSUFFICIENT_STOCK",
                    "Not enough stock in " + wh.getCode() + " to reserve: available " + b.available() + ", requested " + quantity);
        }
        b.reserve(quantity);
        balances.save(b);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void unreserve(Warehouse wh, UUID variantId, int quantity) {
        InventoryBalance b = lock(wh, variantId);
        b.unreserve(quantity);
        balances.save(b);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    InventoryBalance lock(Warehouse wh, UUID variantId) {
        balances.ensure(wh.getCompanyId(), wh.getId(), variantId);
        InventoryBalance b = balances.lock(wh.getId(), variantId).orElseThrow();
        // the row may already be managed with values read before the lock was taken: reload under the lock
        em.refresh(b, LockModeType.PESSIMISTIC_WRITE);
        return b;
    }

    private void record(Warehouse wh, UUID variantId, UUID documentId, StockMovement.Type type, int signedQty, BigDecimal unitCost,
            InventoryBalance after, String key, UUID actor) {
        movements.save(new StockMovement(wh.getCompanyId(), wh.getId(), variantId, documentId, type, signedQty,
                unitCost.setScale(InventoryBalance.COST_SCALE, java.math.RoundingMode.HALF_UP), after.getOnHand(), after.getAvgCost(),
                key, actor, clock.instant()));
    }
}
