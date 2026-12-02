package com.company.erp.modules.inventory.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.inventory.domain.Fulfillment;
import com.company.erp.modules.inventory.domain.FulfillmentLine;
import com.company.erp.modules.inventory.domain.StockDocument;
import com.company.erp.modules.inventory.domain.StockMovement;
import com.company.erp.modules.inventory.domain.StockReservation;
import com.company.erp.modules.inventory.domain.Warehouse;
import com.company.erp.modules.inventory.repository.FulfillmentLineRepository;
import com.company.erp.modules.inventory.repository.FulfillmentRepository;
import com.company.erp.modules.inventory.repository.StockDocumentLineRepository;
import com.company.erp.modules.inventory.repository.StockDocumentRepository;
import com.company.erp.modules.inventory.repository.StockReservationRepository;
import com.company.erp.modules.inventory.repository.WarehouseRepository;
import com.company.erp.modules.inventory.domain.StockDocumentLine;
import com.company.erp.modules.sales.OrderCancelledEvent;
import com.company.erp.modules.sales.OrderLookup;
import com.company.erp.modules.sales.OrderLookup.OrderSnapshot;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.ScopeType;

/**
 * ERP-side fulfillment of sales orders: hold stock for an order (reservations), ship it from a warehouse
 * (SALE movements, consuming the reservation), release holds when the order is cancelled. Units already
 * shipped per order line are the sum of fulfillment lines, so an order line can never ship more than its
 * current quantity.
 */
@Service
public class FulfillmentService {

    public record LineStatus(UUID orderItemId, UUID variantId, String title, String sku, int quantity, int fulfilled, int reserved,
            UUID reservedWarehouseId, int remaining) {
    }

    public record FulfillmentView(UUID id, String number, UUID warehouseId, String warehouseCode, UUID documentId,
            String trackingCompany, String trackingNumber, Instant createdAt, List<FulfillmentLineView> lines) {
    }

    public record FulfillmentLineView(UUID orderItemId, int quantity) {
    }

    public record OrderFulfillment(UUID orderId, String orderName, boolean cancelled, String status, List<LineStatus> lines,
            List<FulfillmentView> fulfillments, boolean canOperate) {
    }

    public record ShipLine(UUID orderItemId, int quantity) {
    }

    public record ShipCommand(UUID warehouseId, String requestId, String trackingCompany, String trackingNumber, List<ShipLine> lines) {
    }

    private final OrderLookup orders;
    private final WarehouseService warehouseService;
    private final WarehouseRepository warehouses;
    private final InventoryService inventory;
    private final StockLedger ledger;
    private final StockReservationRepository reservations;
    private final FulfillmentRepository fulfillments;
    private final FulfillmentLineRepository fulfillmentLines;
    private final StockDocumentRepository documents;
    private final StockDocumentLineRepository documentLines;
    private final java.time.Clock clock;
    private final AccessControl access;
    private final AuditPublisher audit;

    public FulfillmentService(OrderLookup orders, WarehouseService warehouseService, WarehouseRepository warehouses,
            InventoryService inventory, StockLedger ledger, StockReservationRepository reservations, FulfillmentRepository fulfillments,
            FulfillmentLineRepository fulfillmentLines, StockDocumentRepository documents, StockDocumentLineRepository documentLines,
            java.time.Clock clock, AccessControl access, AuditPublisher audit) {
        this.orders = orders;
        this.warehouseService = warehouseService;
        this.warehouses = warehouses;
        this.inventory = inventory;
        this.ledger = ledger;
        this.reservations = reservations;
        this.fulfillments = fulfillments;
        this.fulfillmentLines = fulfillmentLines;
        this.documents = documents;
        this.documentLines = documentLines;
        this.clock = clock;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public OrderFulfillment status(UUID orderId) {
        if (!access.hasAnyScope("inventory:read")) access.require("order:read");
        return view(order(orderId));
    }

    /** Holds the still-unshipped units of every mapped, not yet reserved order line in one warehouse. */
    @Transactional
    public OrderFulfillment reserve(UUID orderId, UUID warehouseId) {
        OrderSnapshot o = order(orderId);
        requireOpen(o);
        Warehouse wh = warehouseService.operable(warehouseId, "inventory:create");
        Map<UUID, Integer> shipped = shipped(o.id());
        Set<UUID> held = reservations.findByCompanyIdAndOrderIdAndStatus(wh.getCompanyId(), o.id(), StockReservation.Status.ACTIVE)
                .stream().map(StockReservation::getOrderItemId).collect(Collectors.toSet());
        int reservedLines = 0;
        int units = 0;
        for (OrderLookup.Line l : o.lines()) {
            int remaining = l.currentQuantity() - shipped.getOrDefault(l.itemId(), 0);
            if (l.variantId() == null || remaining <= 0 || held.contains(l.itemId())) continue;
            ledger.reserve(wh, l.variantId(), remaining);
            reservations.save(new StockReservation(wh.getCompanyId(), wh.getId(), l.variantId(), o.id(), l.itemId(), remaining,
                    CurrentUser.id()));
            reservedLines++;
            units += remaining;
        }
        if (reservedLines == 0) {
            throw ErpException.unprocessable("NOTHING_TO_RESERVE",
                    "No order line needs a reservation (already held, shipped, or not linked to an ERP product)");
        }
        reservations.flush();
        audit.record("fulfillment.reserved", "order", o.id(), "Reserved stock for order " + o.name() + " in " + wh.getCode(),
                Map.of("lines", reservedLines, "units", units));
        return view(o);
    }

    @Transactional
    public OrderFulfillment release(UUID orderId) {
        OrderSnapshot o = order(orderId);
        List<StockReservation> active = reservations.findByCompanyIdAndOrderIdAndStatus(access.requireCompanyId(), o.id(),
                StockReservation.Status.ACTIVE);
        for (StockReservation r : active) access.require("inventory:create", ScopeType.WAREHOUSE, r.getWarehouseId());
        int units = releaseAll(active);
        audit.record("fulfillment.released", "order", o.id(), "Released stock reservations of order " + o.name(), Map.of("units", units));
        return view(o);
    }

    /** Ships units from one warehouse. Lines default to every remaining unit of the mapped order lines. */
    @Transactional
    public OrderFulfillment ship(UUID orderId, ShipCommand c) {
        OrderSnapshot o = order(orderId);
        requireOpen(o);
        Warehouse wh = warehouseService.operable(c.warehouseId(), "inventory:create");
        UUID companyId = wh.getCompanyId();
        if (inventory.replay(companyId, c.requestId()).isPresent()) return view(o);

        Map<UUID, OrderLookup.Line> byItem = o.lines().stream().collect(Collectors.toMap(OrderLookup.Line::itemId, l -> l));
        Map<UUID, Integer> shipped = shipped(o.id());
        List<ShipLine> wanted = new ArrayList<>();
        if (c.lines() == null || c.lines().isEmpty()) {
            for (OrderLookup.Line l : o.lines()) {
                int remaining = l.currentQuantity() - shipped.getOrDefault(l.itemId(), 0);
                if (l.variantId() != null && remaining > 0) wanted.add(new ShipLine(l.itemId(), remaining));
            }
        } else {
            Set<UUID> seen = new HashSet<>();
            for (ShipLine s : c.lines()) {
                if (!seen.add(s.orderItemId())) throw ErpException.badRequest("DUPLICATE_LINE", "Each order line may appear once");
                OrderLookup.Line l = byItem.get(s.orderItemId());
                if (l == null) throw ErpException.badRequest("INVALID_LINE", "The line does not belong to this order");
                if (l.variantId() == null) {
                    throw ErpException.unprocessable("UNMAPPED_LINE", "Line '" + l.title() + "' is not linked to an ERP product variant");
                }
                if (s.quantity() <= 0) continue;
                int remaining = l.currentQuantity() - shipped.getOrDefault(l.itemId(), 0);
                if (s.quantity() > remaining) {
                    throw ErpException.unprocessable("OVER_FULFILLMENT",
                            "Line '" + l.title() + "': only " + remaining + " unit(s) left to ship");
                }
                wanted.add(s);
            }
        }
        if (wanted.isEmpty()) throw ErpException.unprocessable("NOTHING_TO_SHIP", "Nothing left to ship on this order");

        UUID actor = CurrentUser.id();
        UUID fulfillmentId = UUID.randomUUID();
        StockDocument doc = inventory.newDocument(companyId, StockDocument.Type.ISSUE, wh, "Fulfillment of order " + o.name(),
                StockDocument.ReferenceType.FULFILLMENT, fulfillmentId, c.requestId(), actor);
        Fulfillment f = fulfillments.save(new Fulfillment(fulfillmentId, companyId, o.id(), wh.getId(),
                doc.getNumber().replace("GIN", "FUL"), doc.getId(), c.trackingCompany(), c.trackingNumber(), actor));
        Map<UUID, StockReservation> holds = reservations.findByCompanyIdAndOrderIdAndStatus(companyId, o.id(),
                StockReservation.Status.ACTIVE).stream().collect(Collectors.toMap(StockReservation::getOrderItemId, r -> r));
        Map<UUID, Integer> perVariant = new HashMap<>();
        Map<UUID, java.math.BigDecimal> costs = new HashMap<>();
        int units = 0;
        for (ShipLine s : wanted) {
            OrderLookup.Line l = byItem.get(s.orderItemId());
            StockReservation hold = holds.get(l.itemId());
            int fromHold = 0;
            if (hold != null && hold.getWarehouseId().equals(wh.getId())) {
                fromHold = hold.consume(s.quantity());
                reservations.save(hold);
            }
            var r = ledger.outbound(wh, l.variantId(), s.quantity(), fromHold, StockMovement.Type.SALE, doc.getId(),
                    "FUL:" + f.getId() + ":" + l.itemId(), actor);
            fulfillmentLines.save(new FulfillmentLine(companyId, f.getId(), l.itemId(), l.variantId(), s.quantity()));
            perVariant.merge(l.variantId(), s.quantity(), Integer::sum);
            if (r.unitCost() != null) costs.putIfAbsent(l.variantId(), r.unitCost());
            units += s.quantity();
        }
        for (var e : perVariant.entrySet()) {
            documentLines.save(new StockDocumentLine(companyId, doc.getId(), e.getKey(), e.getValue(), null,
                    costs.get(e.getKey()), null));
        }
        doc.posted(actor, clock.instant());
        documents.saveAndFlush(doc);
        audit.record("fulfillment.shipped", "order", o.id(), "Shipped " + f.getNumber() + " for order " + o.name() + " from " + wh.getCode(),
                Map.of("units", units, "lines", wanted.size()));
        return view(o);
    }

    /** Cancelled orders (from the store sync) give their held stock back. */
    @EventListener
    @Transactional
    public void onOrderCancelled(OrderCancelledEvent e) {
        int units = releaseAll(reservations.findByCompanyIdAndOrderIdAndStatus(e.companyId(), e.orderId(), StockReservation.Status.ACTIVE));
        if (units > 0) {
            audit.recordFor(e.companyId(), "fulfillment.released", "order", e.orderId(),
                    "Released stock reservations of a cancelled order", Map.of("units", units));
        }
    }

    // ----------------------------------------------------------------

    private int releaseAll(List<StockReservation> active) {
        int units = 0;
        for (StockReservation r : active) {
            Warehouse wh = warehouses.findById(r.getWarehouseId()).orElseThrow();
            ledger.unreserve(wh, r.getVariantId(), r.getQuantity());
            r.release();
            reservations.save(r);
            units += r.getQuantity();
        }
        reservations.flush();
        return units;
    }

    private OrderSnapshot order(UUID orderId) {
        return orders.find(access.requireCompanyId(), orderId).orElseThrow(() -> ErpException.notFound("order"));
    }

    private static void requireOpen(OrderSnapshot o) {
        if (o.cancelledAt() != null) throw ErpException.unprocessable("ORDER_CANCELLED", "The order is cancelled");
    }

    private Map<UUID, Integer> shipped(UUID orderId) {
        List<Fulfillment> fs = fulfillments.findByCompanyIdAndOrderIdOrderByCreatedAtAsc(access.requireCompanyId(), orderId);
        if (fs.isEmpty()) return Map.of();
        Map<UUID, Integer> out = new HashMap<>();
        fulfillmentLines.findByFulfillmentIdIn(fs.stream().map(Fulfillment::getId).toList())
                .forEach(l -> out.merge(l.getOrderItemId(), l.getQuantity(), Integer::sum));
        return out;
    }

    private OrderFulfillment view(OrderSnapshot o) {
        UUID companyId = access.requireCompanyId();
        Map<UUID, Integer> shipped = shipped(o.id());
        Map<UUID, StockReservation> holds = reservations.findByCompanyIdAndOrderIdAndStatus(companyId, o.id(),
                StockReservation.Status.ACTIVE).stream().collect(Collectors.toMap(StockReservation::getOrderItemId, r -> r));
        List<LineStatus> lines = o.lines().stream().map(l -> {
            int done = shipped.getOrDefault(l.itemId(), 0);
            StockReservation h = holds.get(l.itemId());
            String title = l.variantTitle() == null || l.variantTitle().isBlank() ? l.title() : l.title() + " / " + l.variantTitle();
            return new LineStatus(l.itemId(), l.variantId(), title, l.sku(), l.currentQuantity(), done, h == null ? 0 : h.getQuantity(),
                    h == null ? null : h.getWarehouseId(), Math.max(0, l.currentQuantity() - done));
        }).toList();
        List<Fulfillment> fs = fulfillments.findByCompanyIdAndOrderIdOrderByCreatedAtAsc(companyId, o.id());
        Map<UUID, List<FulfillmentLineView>> fLines = new HashMap<>();
        if (!fs.isEmpty()) {
            fulfillmentLines.findByFulfillmentIdIn(fs.stream().map(Fulfillment::getId).toList()).forEach(l -> fLines
                    .computeIfAbsent(l.getFulfillmentId(), k -> new ArrayList<>()).add(new FulfillmentLineView(l.getOrderItemId(), l.getQuantity())));
        }
        Map<UUID, Warehouse> whs = warehouses.findByCompanyIdAndIdIn(companyId,
                fs.stream().map(Fulfillment::getWarehouseId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Warehouse::getId, w -> w));
        List<FulfillmentView> views = fs.stream().map(f -> new FulfillmentView(f.getId(), f.getNumber(), f.getWarehouseId(),
                whs.containsKey(f.getWarehouseId()) ? whs.get(f.getWarehouseId()).getCode() : null, f.getDocumentId(), f.getTrackingCompany(),
                f.getTrackingNumber(), f.getCreatedAt(), fLines.getOrDefault(f.getId(), List.of()))).toList();
        int total = lines.stream().mapToInt(LineStatus::quantity).sum();
        int done = lines.stream().mapToInt(l -> Math.min(l.fulfilled(), l.quantity())).sum();
        String status = o.cancelledAt() != null ? "CANCELLED" : total > 0 && done >= total ? "FULFILLED" : done > 0 ? "PARTIAL"
                : holds.isEmpty() ? "OPEN" : "RESERVED";
        boolean canOperate = access.hasAnyScope("inventory:create");
        return new OrderFulfillment(o.id(), o.name(), o.cancelledAt() != null, status, lines, views, canOperate);
    }

}
