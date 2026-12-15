package com.company.erp.modules.sales.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.access.MemberDirectory;
import com.company.erp.modules.sales.OrderWorkflow;
import com.company.erp.modules.sales.SalesImport;
import com.company.erp.modules.sales.domain.OrderItem;
import com.company.erp.modules.sales.domain.OrderWork;
import com.company.erp.modules.sales.domain.SalesOrder;
import com.company.erp.modules.sales.repository.OrderItemRepository;
import com.company.erp.modules.sales.repository.OrderRepository;
import com.company.erp.modules.sales.repository.OrderWorkRepository;
import com.company.erp.modules.stores.StoreDirectory;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;

import tools.jackson.databind.json.JsonMapper;

/**
 * Fulfillment board for self-fulfilled store orders: each order has an ERP-owned stage, assignee and due date
 * (placed + store handling days). Store imports keep it in sync: new orders start NEW, orders cancelled or changed after
 * production started are flagged, orders fulfilled in the store become SHIPPED.
 */
@Service
public class OrderWorkService implements OrderWorkflow {

    public record CardItem(UUID itemId, String title, String variantTitle, String sku, int quantity, List<SalesImport.Attribute> attributes) {
    }

    public record Card(UUID orderId, String orderName, UUID storeId, String storeName, Instant placedAt, Instant dueAt, boolean overdue,
            String stage, String flag, UUID assigneeUserId, String assigneeName, String financialStatus, String storeFulfillmentStatus,
            String email, SalesImport.ShippingData shipping, String shippingMethod, String note, String internalNote, List<CardItem> items,
            long version) {
    }

    public record Counts(Map<String, Long> byStage, long overdue, long flagged) {
    }

    public record BoardFilter(OrderWork.Stage stage, UUID assigneeId, boolean unassigned, boolean overdue, boolean flagged, UUID storeId,
            String q) {
    }

    public record UpdateCommand(OrderWork.Stage stage, UUID assigneeUserId, String internalNote, Long version) {
    }

    private static final Set<OrderWork.Stage> OPEN = EnumSet.of(OrderWork.Stage.NEW, OrderWork.Stage.IN_PRODUCTION,
            OrderWork.Stage.READY_TO_SHIP, OrderWork.Stage.ON_HOLD);

    private final OrderWorkRepository works;
    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final StoreDirectory stores;
    private final MemberDirectory members;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final JsonMapper json;
    private final Clock clock;

    public OrderWorkService(OrderWorkRepository works, OrderRepository orders, OrderItemRepository items, StoreDirectory stores,
            MemberDirectory members, AccessControl access, AuditPublisher audit, JsonMapper json, Clock clock) {
        this.works = works;
        this.orders = orders;
        this.items = items;
        this.stores = stores;
        this.members = members;
        this.access = access;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- board

    @Transactional(readOnly = true)
    public PageResponse<Card> board(BoardFilter f, Pageable pageable) {
        access.require("fulfillment:read");
        UUID companyId = access.requireCompanyId();
        var page = works.board(companyId, f.stage(), OPEN, f.assigneeId(), f.unassigned(), f.overdue(), clock.instant(), f.flagged(),
                f.storeId(), f.q() == null || f.q().isBlank() ? null : f.q().trim(), pageable);
        return PageResponse.of(page, cards(companyId, page.getContent()));
    }

    @Transactional(readOnly = true)
    public Counts counts() {
        access.require("fulfillment:read");
        UUID companyId = access.requireCompanyId();
        Map<String, Long> by = new LinkedHashMap<>();
        for (OrderWork.Stage s : OrderWork.Stage.values()) by.put(s.name(), 0L);
        works.stageCounts(companyId).forEach(c -> by.put(c.getStage().name(), c.getCount()));
        return new Counts(by, works.countOverdue(companyId, clock.instant()), works.countByCompanyIdAndFlagIsNotNull(companyId));
    }

    /** Production / packing sheets: full shipping data and personalisation, in the requested order. */
    @Transactional(readOnly = true)
    public List<Card> print(List<UUID> orderIds) {
        access.require("fulfillment:read");
        UUID companyId = access.requireCompanyId();
        if (orderIds == null || orderIds.isEmpty()) return List.of();
        if (orderIds.size() > 200) throw ErpException.badRequest("TOO_MANY", "Print at most 200 orders at once");
        List<OrderWork> ws = works.findByCompanyIdAndOrderIdIn(companyId, new HashSet<>(orderIds));
        Map<UUID, Card> byId = ws.stream().map(cards(companyId, ws)).collect(Collectors.toMap(Card::orderId, c -> c));
        return orderIds.stream().map(byId::get).filter(c -> c != null).toList();
    }

    @Transactional
    public Card update(UUID orderId, UpdateCommand c) {
        access.require("fulfillment:update");
        UUID companyId = access.requireCompanyId();
        OrderWork w = works.lock(companyId, orderId).orElseThrow(() -> ErpException.notFound("order"));
        if (c.version() == null || c.version().longValue() != w.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The order was updated by someone else. Reload and try again.");
        }
        apply(w, c.stage(), c.assigneeUserId(), true, c.internalNote());
        works.saveAndFlush(w);
        return cards(companyId, List.of(w)).apply(w);
    }

    /** Moves and / or assigns many orders at once (all or nothing). */
    @Transactional
    public int bulk(List<UUID> orderIds, OrderWork.Stage stage, UUID assigneeUserId, boolean assign) {
        access.require("fulfillment:update");
        UUID companyId = access.requireCompanyId();
        if (orderIds == null || orderIds.isEmpty() || orderIds.size() > 200) {
            throw ErpException.badRequest("INVALID_SELECTION", "Select between 1 and 200 orders");
        }
        int n = 0;
        for (UUID id : new java.util.LinkedHashSet<>(orderIds)) {
            OrderWork w = works.lock(companyId, id).orElseThrow(() -> ErpException.notFound("order"));
            apply(w, stage, assigneeUserId, assign, w.getInternalNote());
            works.save(w);
            n++;
        }
        works.flush();
        return n;
    }

    @Transactional
    public Card acknowledge(UUID orderId) {
        access.require("fulfillment:update");
        UUID companyId = access.requireCompanyId();
        OrderWork w = works.lock(companyId, orderId).orElseThrow(() -> ErpException.notFound("order"));
        if (w.getFlag() != null) {
            audit.record("fulfillment.flag_acknowledged", "order", orderId, "Acknowledged " + w.getFlag().name().toLowerCase(),
                    Map.of("flag", w.getFlag().name()));
            w.acknowledge();
            works.saveAndFlush(w);
        }
        return cards(companyId, List.of(w)).apply(w);
    }

    // ---------------------------------------------------------------- store import & shipments (system)

    /**
     * Called inside the order import transaction. {@code becameCancelled} is null for a newly created order.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void track(SalesOrder o, String signature, Boolean becameCancelled) {
        Instant now = clock.instant();
        OrderWork w = works.findByOrderId(o.getId()).orElse(null);
        boolean storeFulfilled = "FULFILLED".equalsIgnoreCase(o.getFulfillmentStatus());
        if (w == null) {
            OrderWork.Stage stage = o.getCancelledAt() != null ? OrderWork.Stage.CANCELLED
                    : storeFulfilled ? OrderWork.Stage.SHIPPED : OrderWork.Stage.NEW;
            int days = stores.find(o.getCompanyId(), o.getStoreId()).map(StoreDirectory.StoreInfo::handlingDays).orElse(3);
            Instant placed = o.getPlacedAt() == null ? now : o.getPlacedAt();
            works.save(new OrderWork(o.getCompanyId(), o.getId(), stage, placed.plus(Duration.ofDays(days)), signature, now));
            return;
        }
        w.itemsChanged(signature);
        if (o.getCancelledAt() != null) {
            w.cancelled(now);
        } else if (storeFulfilled) {
            w.shipped(now);
        }
        works.save(w);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void shipmentRecorded(UUID companyId, UUID orderId, boolean complete) {
        works.lock(companyId, orderId).ifPresent(w -> {
            if (complete) w.shipped(clock.instant());
            else w.partiallyShipped(clock.instant());
            works.save(w);
        });
    }

    // ----------------------------------------------------------------

    private void apply(OrderWork w, OrderWork.Stage stage, UUID assignee, boolean assign, String note) {
        Instant now = clock.instant();
        if (stage != null && stage != w.getStage()) {
            OrderWork.Stage before = w.getStage();
            w.move(stage, now);
            audit.record("fulfillment.stage_changed", "order", w.getOrderId(), "Moved order to " + stage.name().toLowerCase(),
                    Map.of("from", before.name(), "to", stage.name()));
        }
        if (assign && !java.util.Objects.equals(assignee, w.getAssigneeUserId())) {
            if (assignee != null && !members.isActiveMember(w.getCompanyId(), assignee)) {
                throw ErpException.badRequest("INVALID_ASSIGNEE", "The assignee is not an active member of the company");
            }
            w.assign(assignee);
            audit.record("fulfillment.assigned", "order", w.getOrderId(), "Assigned order",
                    assignee == null ? Map.of() : Map.of("assigneeUserId", assignee));
        }
        w.note(note);
    }

    private Function<OrderWork, Card> cards(UUID companyId, List<OrderWork> list) {
        Set<UUID> orderIds = list.stream().map(OrderWork::getOrderId).collect(Collectors.toSet());
        Map<UUID, SalesOrder> os = orderIds.isEmpty() ? Map.of()
                : orders.findByCompanyIdAndIdIn(companyId, orderIds).stream().collect(Collectors.toMap(SalesOrder::getId, o -> o));
        Map<UUID, List<OrderItem>> its = orderIds.isEmpty() ? Map.of()
                : items.findByOrderIdIn(orderIds).stream().collect(Collectors.groupingBy(OrderItem::getOrderId));
        Map<UUID, StoreDirectory.StoreInfo> ss = stores.findAll(companyId,
                os.values().stream().map(SalesOrder::getStoreId).collect(Collectors.toSet()));
        Map<UUID, MemberDirectory.MemberInfo> people = members.find(companyId,
                list.stream().map(OrderWork::getAssigneeUserId).filter(x -> x != null).collect(Collectors.toSet()));
        Instant now = clock.instant();
        return w -> {
            SalesOrder o = os.get(w.getOrderId());
            List<CardItem> lines = new ArrayList<>();
            for (OrderItem i : its.getOrDefault(w.getOrderId(), List.of()).stream()
                    .sorted(Comparator.comparing(OrderItem::getTitle)).toList()) {
                if (i.getCurrentQuantity() <= 0) continue;
                lines.add(new CardItem(i.getId(), i.getTitle(), i.getVariantTitle(), i.getSku(), i.getCurrentQuantity(),
                        OrderJson.attributes(json, i.getCustomAttributes())));
            }
            StoreDirectory.StoreInfo s = o == null ? null : ss.get(o.getStoreId());
            MemberDirectory.MemberInfo m = w.getAssigneeUserId() == null ? null : people.get(w.getAssigneeUserId());
            boolean overdue = w.getStage().open() && w.getDueAt() != null && w.getDueAt().isBefore(now);
            return new Card(w.getOrderId(), o == null ? null : o.getName(), o == null ? null : o.getStoreId(), s == null ? null : s.name(),
                    o == null ? null : o.getPlacedAt(), w.getDueAt(), overdue, w.getStage().name(), w.getFlag() == null ? null : w.getFlag().name(),
                    w.getAssigneeUserId(), m == null ? null : (m.fullName() == null ? m.email() : m.fullName()),
                    o == null ? null : o.getFinancialStatus(), o == null ? null : o.getFulfillmentStatus(), o == null ? null : o.getEmail(),
                    o == null ? null : OrderJson.shipping(json, o), o == null ? null : o.getShippingMethod(), o == null ? null : o.getNote(),
                    w.getInternalNote(), lines, w.getVersion() == null ? 0 : w.getVersion());
        };
    }
}
