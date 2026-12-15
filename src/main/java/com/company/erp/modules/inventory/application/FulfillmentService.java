package com.company.erp.modules.inventory.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.inventory.ShipmentDirectory;
import com.company.erp.modules.inventory.ShipmentRecordedEvent;
import com.company.erp.modules.inventory.domain.Fulfillment;
import com.company.erp.modules.inventory.domain.FulfillmentLine;
import com.company.erp.modules.inventory.domain.StockDocument;
import com.company.erp.modules.inventory.domain.StockDocumentLine;
import com.company.erp.modules.inventory.domain.StockMovement;
import com.company.erp.modules.inventory.domain.StockReservation;
import com.company.erp.modules.inventory.domain.Warehouse;
import com.company.erp.modules.inventory.repository.FulfillmentLineRepository;
import com.company.erp.modules.inventory.repository.FulfillmentRepository;
import com.company.erp.modules.inventory.repository.StockDocumentLineRepository;
import com.company.erp.modules.inventory.repository.StockDocumentRepository;
import com.company.erp.modules.inventory.repository.StockReservationRepository;
import com.company.erp.modules.inventory.repository.WarehouseRepository;
import com.company.erp.modules.sales.OrderCancelledEvent;
import com.company.erp.modules.sales.OrderLookup;
import com.company.erp.modules.sales.OrderLookup.OrderSnapshot;
import com.company.erp.modules.sales.OrderWorkflow;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.persistence.DocumentNumbers;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.ScopeType;

/**
 * ERP-side fulfillment of store orders: hold stock (reservations), ship from a warehouse (SALE movements consuming the hold)
 * or — for made-to-order goods not kept in stock — record the shipment without touching stock. Units already shipped per
 * order line are the sum of shipment lines, so a line never ships more than its current quantity. Every shipment of a store
 * order is pushed to the store (tracking, customer notification) by the store integration via {@link ShipmentRecordedEvent}.
 */
@Service
public class FulfillmentService implements ShipmentDirectory {

    public record LineStatus(UUID orderItemId, UUID variantId, String title, String sku, int quantity, int fulfilled, int reserved,
            UUID reservedWarehouseId, int remaining) {
    }

    public record FulfillmentView(UUID id, String number, UUID warehouseId, String warehouseCode, UUID documentId,
            String trackingCompany, String trackingNumber, String trackingUrl, String storeStatus, String storeError, Instant createdAt,
            List<FulfillmentLineView> lines) {
    }

    public record FulfillmentLineView(UUID orderItemId, int quantity) {
    }

    public record OrderFulfillment(UUID orderId, String orderName, boolean cancelled, String status, List<LineStatus> lines,
            List<FulfillmentView> fulfillments, boolean canOperate) {
    }

    public record ShipLine(UUID orderItemId, int quantity) {
    }

    /** {@code warehouseId} null = ship without stock (made-to-order); {@code notifyCustomer}: let the store e-mail the buyer. */
    public record ShipCommand(UUID warehouseId, String requestId, String trackingCompany, String trackingNumber, String trackingUrl,
            boolean notifyCustomer, List<ShipLine> lines) {

        public ShipCommand(UUID warehouseId, String requestId, String trackingCompany, String trackingNumber, List<ShipLine> lines) {
            this(warehouseId, requestId, trackingCompany, trackingNumber, null, true, lines);
        }
    }

    private final OrderLookup orders;
    private final OrderWorkflow workflow;
    private final WarehouseService warehouseService;
    private final WarehouseRepository warehouses;
    private final InventoryService inventory;
    private final StockLedger ledger;
    private final StockReservationRepository reservations;
    private final FulfillmentRepository fulfillments;
    private final FulfillmentLineRepository fulfillmentLines;
    private final StockDocumentRepository documents;
    private final StockDocumentLineRepository documentLines;
    private final DocumentNumbers numbers;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final AccessControl access;
    private final AuditPublisher audit;

    public FulfillmentService(OrderLookup orders, OrderWorkflow workflow, WarehouseService warehouseService, WarehouseRepository warehouses,
            InventoryService inventory, StockLedger ledger, StockReservationRepository reservations, FulfillmentRepository fulfillments,
            FulfillmentLineRepository fulfillmentLines, StockDocumentRepository documents, StockDocumentLineRepository documentLines,
            DocumentNumbers numbers, ApplicationEventPublisher events, Clock clock, AccessControl access, AuditPublisher audit) {
        this.orders = orders;
        this.workflow = workflow;
        this.warehouseService = warehouseService;
        this.warehouses = warehouses;
        this.inventory = inventory;
        this.ledger = ledger;
        this.reservations = reservations;
        this.fulfillments = fulfillments;
        this.fulfillmentLines = fulfillmentLines;
        this.documents = documents;
        this.documentLines = documentLines;
        this.numbers = numbers;
        this.events = events;
        this.clock = clock;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public OrderFulfillment status(UUID orderId) {
        if (!access.hasAnyScope("inventory:read") && !access.has("fulfillment:read")) access.require("order:read");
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

    /**
     * Records a shipment. With a warehouse: needs inventory:create there, every line must be linked to an ERP variant and
     * stock is issued (consuming that warehouse's hold). Without: needs fulfillment:update and stock is not touched.
     * Lines default to every remaining unit. Idempotent on {@code requestId}.
     */
    @Transactional
    public OrderFulfillment ship(UUID orderId, ShipCommand c) {
        OrderSnapshot o = order(orderId);
        requireOpen(o);
        UUID companyId = access.requireCompanyId();
        Warehouse wh = null;
        if (c.warehouseId() != null) wh = warehouseService.operable(c.warehouseId(), "inventory:create");
        else access.require("fulfillment:update");
        if (c.requestId() != null && !c.requestId().isBlank()
                && (fulfillments.findByCompanyIdAndRequestId(companyId, c.requestId().trim()).isPresent()
                        || inventory.replay(companyId, c.requestId()).isPresent())) {
            return view(o);
        }
        boolean stock = wh != null;

        Map<UUID, OrderLookup.Line> byItem = o.lines().stream().collect(Collectors.toMap(OrderLookup.Line::itemId, l -> l));
        Map<UUID, Integer> shipped = shipped(o.id());
        List<ShipLine> wanted = new ArrayList<>();
        if (c.lines() == null || c.lines().isEmpty()) {
            for (OrderLookup.Line l : o.lines()) {
                int remaining = l.currentQuantity() - shipped.getOrDefault(l.itemId(), 0);
                if ((!stock || l.variantId() != null) && remaining > 0) wanted.add(new ShipLine(l.itemId(), remaining));
            }
        } else {
            Set<UUID> seen = new HashSet<>();
            for (ShipLine s : c.lines()) {
                if (!seen.add(s.orderItemId())) throw ErpException.badRequest("DUPLICATE_LINE", "Each order line may appear once");
                OrderLookup.Line l = byItem.get(s.orderItemId());
                if (l == null) throw ErpException.badRequest("INVALID_LINE", "The line does not belong to this order");
                if (stock && l.variantId() == null) {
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
        StockDocument doc = stock ? inventory.newDocument(companyId, StockDocument.Type.ISSUE, wh, "Fulfillment of order " + o.name(),
                StockDocument.ReferenceType.FULFILLMENT, fulfillmentId, c.requestId(), actor) : null;
        Fulfillment f = new Fulfillment(fulfillmentId, companyId, o.id(), stock ? wh.getId() : null, numbers.next(companyId, "FUL"),
                doc == null ? null : doc.getId(), c.trackingCompany(), c.trackingNumber(), stock ? null : c.requestId(), actor);
        f.tracking(c.trackingUrl(), c.notifyCustomer());
        if (o.externalId() != null) f.shopifyPending();
        fulfillments.save(f);

        Map<UUID, StockReservation> holds = reservations.findByCompanyIdAndOrderIdAndStatus(companyId, o.id(),
                StockReservation.Status.ACTIVE).stream().collect(Collectors.toMap(StockReservation::getOrderItemId, r -> r));
        Map<UUID, Integer> perVariant = new HashMap<>();
        Map<UUID, BigDecimal> costs = new HashMap<>();
        int units = 0;
        for (ShipLine s : wanted) {
            OrderLookup.Line l = byItem.get(s.orderItemId());
            if (stock) {
                StockReservation hold = holds.get(l.itemId());
                int fromHold = 0;
                if (hold != null && hold.getWarehouseId().equals(wh.getId())) {
                    fromHold = hold.consume(s.quantity());
                    reservations.save(hold);
                }
                var r = ledger.outbound(wh, l.variantId(), s.quantity(), fromHold, StockMovement.Type.SALE, doc.getId(),
                        "FUL:" + f.getId() + ":" + l.itemId(), actor);
                perVariant.merge(l.variantId(), s.quantity(), Integer::sum);
                if (r.unitCost() != null) costs.putIfAbsent(l.variantId(), r.unitCost());
            }
            fulfillmentLines.save(new FulfillmentLine(companyId, f.getId(), l.itemId(), l.variantId(), s.quantity()));
            units += s.quantity();
        }
        if (stock) {
            for (var e : perVariant.entrySet()) {
                documentLines.save(new StockDocumentLine(companyId, doc.getId(), e.getKey(), e.getValue(), null, costs.get(e.getKey()), null));
            }
            doc.posted(actor, clock.instant());
            documents.saveAndFlush(doc);
        }
        fulfillmentLines.flush();

        Map<UUID, Integer> after = shipped(o.id());
        boolean complete = o.lines().stream().allMatch(l -> after.getOrDefault(l.itemId(), 0) >= l.currentQuantity());
        workflow.shipmentRecorded(companyId, o.id(), complete);
        if (o.externalId() != null) events.publishEvent(new ShipmentRecordedEvent(companyId, f.getId(), o.id(), o.storeId()));
        audit.record("fulfillment.shipped", "order", o.id(),
                "Shipped " + f.getNumber() + " for order " + o.name() + (stock ? " from " + wh.getCode() : " (no stock)"),
                Map.of("units", units, "lines", wanted.size(), "withStock", stock));
        return view(o);
    }

    /** Pushes a shipment to the store again after a failure (e.g. once the app was granted the missing permission). */
    @Transactional
    public OrderFulfillment retryStorePush(UUID orderId, UUID fulfillmentId) {
        access.require("fulfillment:update");
        OrderSnapshot o = order(orderId);
        Fulfillment f = fulfillments.findByIdAndCompanyId(fulfillmentId, access.requireCompanyId())
                .filter(x -> x.getOrderId().equals(o.id())).orElseThrow(() -> ErpException.notFound("fulfillment"));
        if (f.getShopifyStatus() != Fulfillment.ShopifyStatus.FAILED || o.externalId() == null) {
            throw ErpException.unprocessable("NOT_RETRYABLE", "Only a shipment whose store update failed can be pushed again");
        }
        f.shopifyPending();
        fulfillments.saveAndFlush(f);
        events.publishEvent(new ShipmentRecordedEvent(f.getCompanyId(), f.getId(), o.id(), o.storeId()));
        audit.record("fulfillment.store_push_retried", "order", o.id(), "Retried pushing " + f.getNumber() + " to the store", Map.of());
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

    // ---------------------------------------------------------------- ShipmentDirectory (store integrations)

    @Override
    @Transactional(readOnly = true)
    public Optional<Shipment> find(UUID companyId, UUID fulfillmentId) {
        return fulfillments.findByIdAndCompanyId(fulfillmentId, companyId).map(f -> new Shipment(f.getId(), f.getOrderId(), f.getNumber(),
                f.getTrackingCompany(), f.getTrackingNumber(), f.getTrackingUrl(), f.isNotifyCustomer(),
                fulfillmentLines.findByFulfillmentId(f.getId()).stream().map(l -> new Line(l.getOrderItemId(), l.getQuantity())).toList()));
    }

    @Override
    @Transactional
    public void markStoreSynced(UUID companyId, UUID fulfillmentId, String externalFulfillmentId) {
        fulfillments.findByIdAndCompanyId(fulfillmentId, companyId).ifPresent(f -> {
            f.shopifySynced(externalFulfillmentId);
            fulfillments.save(f);
            audit.recordFor(companyId, "fulfillment.store_synced", "order", f.getOrderId(), "Shipment " + f.getNumber() + " sent to the store",
                    Map.of());
        });
    }

    @Override
    @Transactional
    public void markStoreFailed(UUID companyId, UUID fulfillmentId, String error) {
        fulfillments.findByIdAndCompanyId(fulfillmentId, companyId).ifPresent(f -> {
            f.shopifyFailed(error);
            fulfillments.save(f);
        });
    }

    @Override
    @Transactional
    public void markStoreNotApplicable(UUID companyId, UUID fulfillmentId) {
        fulfillments.findByIdAndCompanyId(fulfillmentId, companyId).ifPresent(f -> {
            f.shopifyNotApplicable();
            fulfillments.save(f);
        });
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
        Set<UUID> whIds = fs.stream().map(Fulfillment::getWarehouseId).filter(x -> x != null).collect(Collectors.toSet());
        Map<UUID, Warehouse> whs = whIds.isEmpty() ? Map.of()
                : warehouses.findByCompanyIdAndIdIn(companyId, whIds).stream().collect(Collectors.toMap(Warehouse::getId, w -> w));
        List<FulfillmentView> views = fs.stream().map(f -> new FulfillmentView(f.getId(), f.getNumber(), f.getWarehouseId(),
                f.getWarehouseId() != null && whs.containsKey(f.getWarehouseId()) ? whs.get(f.getWarehouseId()).getCode() : null,
                f.getDocumentId(), f.getTrackingCompany(), f.getTrackingNumber(), f.getTrackingUrl(), f.getShopifyStatus().name(),
                f.getShopifyError(), f.getCreatedAt(), fLines.getOrDefault(f.getId(), List.of()))).toList();
        int total = lines.stream().mapToInt(LineStatus::quantity).sum();
        int done = lines.stream().mapToInt(l -> Math.min(l.fulfilled(), l.quantity())).sum();
        String status = o.cancelledAt() != null ? "CANCELLED" : total > 0 && done >= total ? "FULFILLED" : done > 0 ? "PARTIAL"
                : holds.isEmpty() ? "OPEN" : "RESERVED";
        boolean canOperate = access.hasAnyScope("inventory:create") || access.has("fulfillment:update");
        return new OrderFulfillment(o.id(), o.name(), o.cancelledAt() != null, status, lines, views, canOperate);
    }
}
