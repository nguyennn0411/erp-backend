package com.company.erp.modules.sales.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.customers.CustomerImport;
import com.company.erp.modules.products.ProductCatalog;
import com.company.erp.modules.sales.OrderCancelledEvent;
import com.company.erp.modules.sales.OrderLookup;
import com.company.erp.modules.sales.SalesImport;
import com.company.erp.modules.sales.SalesStatistics;
import com.company.erp.modules.sales.domain.OrderItem;
import com.company.erp.modules.sales.domain.SalesOrder;
import com.company.erp.modules.sales.repository.OrderItemRepository;
import com.company.erp.modules.sales.repository.OrderRepository;
import com.company.erp.modules.sales.repository.OrderWorkRepository;
import com.company.erp.modules.stores.StoreDirectory;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.export.Csv;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.PermissionDeniedException;
import com.company.erp.shared.security.ScopeType;

import tools.jackson.databind.json.JsonMapper;

/** Orders synced from stores. Read access: order:read company-wide or STORE-scoped. */
@Service
public class OrderService implements SalesImport, SalesStatistics, OrderLookup {

    private static final UUID NONE = new UUID(0, 0);
    private static final Instant MIN = Instant.parse("1970-01-01T00:00:00Z");
    private static final Instant MAX = Instant.parse("9999-01-01T00:00:00Z");

    public record OrderRow(UUID id, UUID storeId, String storeName, String name, UUID customerId, String customerName,
            String email, String financialStatus, String fulfillmentStatus, String currency, BigDecimal totalPrice,
            BigDecimal totalRefunded, int itemCount, Instant placedAt, Instant cancelledAt) {
    }

    public record ItemView(UUID id, String title, String variantTitle, String sku, int quantity, int currentQuantity,
            BigDecimal unitPrice, UUID variantId, List<SalesImport.Attribute> attributes) {
    }

    public record WorkView(String stage, Instant dueAt, UUID assigneeUserId, String flag) {
    }

    public record OrderDetail(OrderRow order, List<ItemView> items, String externalId, Instant closedAt, Instant externalUpdatedAt,
            String note, SalesImport.ShippingData shipping, String shippingMethod, WorkView work) {
    }

    public record Filter(UUID storeId, UUID customerId, String financialStatus, String fulfillmentStatus, Instant from, Instant to,
            String q) {
    }

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final StoreDirectory stores;
    private final CustomerImport customers;
    private final ProductCatalog catalog;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final ApplicationEventPublisher events;
    private final OrderWorkRepository works;
    private final OrderWorkService workflow;
    private final JsonMapper json;

    public OrderService(OrderRepository orders, OrderItemRepository items, StoreDirectory stores, CustomerImport customers,
            ProductCatalog catalog, AccessControl access, AuditPublisher audit, ApplicationEventPublisher events, OrderWorkRepository works,
            OrderWorkService workflow, JsonMapper json) {
        this.works = works;
        this.workflow = workflow;
        this.json = json;
        this.events = events;
        this.orders = orders;
        this.items = items;
        this.stores = stores;
        this.customers = customers;
        this.catalog = catalog;
        this.access = access;
        this.audit = audit;
    }

    // ---------------------------------------------------------------- UI API

    @Transactional(readOnly = true)
    public PageResponse<OrderRow> list(Filter f, Pageable pageable) {
        UUID companyId = access.requireCompanyId();
        Set<UUID> readable = stores.readableStoreIds("order:read");
        if (f.storeId() != null && readable != null && !readable.contains(f.storeId())) {
            throw new PermissionDeniedException("order:read");
        }
        var page = orders.search(companyId, readable != null, readable == null || readable.isEmpty() ? Set.of(NONE) : readable,
                f.storeId(), f.customerId(), blank(f.financialStatus()), blank(f.fulfillmentStatus()),
                f.from() == null ? MIN : f.from(), f.to() == null ? MAX : f.to(), blank(f.q()), pageable);
        return PageResponse.of(page, rowMapper(companyId, page.getContent()));
    }

    @Transactional(readOnly = true)
    public OrderDetail get(UUID id) {
        UUID companyId = access.requireCompanyId();
        SalesOrder o = orders.findByIdAndCompanyId(id, companyId).orElseThrow(() -> ErpException.notFound("order"));
        access.require("order:read", ScopeType.STORE, o.getStoreId());
        List<ItemView> lines = items.findByOrderIdOrderByTitleAsc(o.getId()).stream().map(i -> new ItemView(i.getId(), i.getTitle(),
                i.getVariantTitle(), i.getSku(), i.getQuantity(), i.getCurrentQuantity(), i.getUnitPrice(), i.getVariantId(),
                OrderJson.attributes(json, i.getCustomAttributes()))).toList();
        WorkView work = works.findByOrderId(o.getId()).map(w -> new WorkView(w.getStage().name(), w.getDueAt(), w.getAssigneeUserId(),
                w.getFlag() == null ? null : w.getFlag().name())).orElse(null);
        return new OrderDetail(rowMapper(companyId, List.of(o)).apply(o), lines, o.getExternalId(), o.getClosedAt(),
                o.getExternalUpdatedAt(), o.getNote(), OrderJson.shipping(json, o), o.getShippingMethod(), work);
    }

    @Transactional(readOnly = true)
    public byte[] exportCsv(Filter f) {
        UUID companyId = access.requireCompanyId();
        Set<UUID> readable = stores.readableStoreIds("order:export");
        var page = orders.search(companyId, readable != null, readable == null || readable.isEmpty() ? Set.of(NONE) : readable,
                f.storeId(), f.customerId(), blank(f.financialStatus()), blank(f.fulfillmentStatus()),
                f.from() == null ? MIN : f.from(), f.to() == null ? MAX : f.to(), blank(f.q()),
                PageRequest.of(0, 50_000, Sort.by(Sort.Direction.DESC, "placedAt")));
        var map = rowMapper(companyId, page.getContent());
        Csv csv = new Csv().row("store", "order", "placed_at", "customer", "financial_status", "fulfillment_status", "currency",
                "total", "refunded", "items", "cancelled_at");
        page.getContent().stream().map(map).forEach(r -> csv.row(r.storeName(), r.name(), r.placedAt(), r.customerName(),
                r.financialStatus(), r.fulfillmentStatus(), r.currency(), r.totalPrice(), r.totalRefunded(), r.itemCount(), r.cancelledAt()));
        audit.record("order.exported", "order", null, "Exported orders", Map.of("rows", page.getNumberOfElements()));
        return csv.bytes();
    }

    // ---------------------------------------------------------------- SalesImport

    @Override
    @Transactional
    public boolean importOrder(UUID companyId, UUID storeId, UUID customerId, OrderData d) {
        SalesOrder o = orders.findByStoreIdAndExternalId(storeId, d.externalId()).orElse(null);
        boolean created = o == null;
        if (!created && o.getExternalUpdatedAt() != null && d.updatedAt() != null && d.updatedAt().isBefore(o.getExternalUpdatedAt())) {
            return false; // stale (out-of-order) payload
        }
        if (created) o = new SalesOrder(companyId, storeId, d.externalId());
        boolean becameCancelled = o.getCancelledAt() == null && d.cancelledAt() != null;
        int count = d.items().stream().mapToInt(SalesImport.ItemData::currentQuantity).sum();
        o.apply(d.name(), customerId, d.email(), d.financialStatus(), d.fulfillmentStatus(), d.currency(), d.totalPrice(),
                d.totalRefunded(), count, d.placedAt(), d.cancelledAt(), d.closedAt(), d.updatedAt());
        SalesImport.ShippingData ship = d.shipping();
        o.shipping(d.note(), ship == null ? null : ship.name(), ship == null ? null : ship.phone(),
                ship == null ? null : OrderJson.write(json, ship), d.shippingMethod());
        orders.saveAndFlush(o);
        Map<String, OrderItem> existing = new HashMap<>();
        items.findByOrderId(o.getId()).forEach(i -> existing.put(i.getExternalId(), i));
        Set<String> seen = new HashSet<>();
        for (SalesImport.ItemData it : d.items()) {
            seen.add(it.externalId());
            OrderItem item = existing.getOrDefault(it.externalId(), new OrderItem(companyId, o.getId(), it.externalId()));
            item.apply(it.title(), it.variantTitle(), it.sku(), it.quantity(), it.currentQuantity(), it.unitPrice(),
                    it.externalVariantId(), catalog.variantIdForExternal(storeId, it.externalVariantId()).orElse(null));
            item.attributes(OrderJson.write(json, it.attributes() == null ? List.of() : it.attributes()));
            items.save(item);
        }
        existing.values().stream().filter(i -> !seen.contains(i.getExternalId())).forEach(items::delete);
        workflow.track(o, OrderJson.signature(d.items()), created ? null : Boolean.valueOf(becameCancelled));
        if (becameCancelled && !created) events.publishEvent(new OrderCancelledEvent(companyId, o.getId()));
        return created;
    }

    @Override
    @Transactional
    public int redactCustomerEmails(UUID companyId, UUID storeId, UUID customerId) {
        orders.redactItemAttributes(companyId, storeId, customerId);
        return orders.redactEmails(companyId, storeId, customerId);
    }

    @Override
    @Transactional
    public int redactStoreEmails(UUID companyId, UUID storeId) {
        orders.redactItemAttributes(companyId, storeId, null);
        return orders.redactStoreEmails(companyId, storeId);
    }

    @Override
    @Transactional(readOnly = true)
    public long orderCount(UUID storeId) {
        return orders.countByStoreId(storeId);
    }

    // ---------------------------------------------------------------- OrderLookup

    @Override
    @Transactional(readOnly = true)
    public Optional<OrderSnapshot> find(UUID companyId, UUID orderId) {
        return orders.findById(orderId).filter(o -> o.getCompanyId().equals(companyId)).map(o -> new OrderSnapshot(o.getId(),
                o.getStoreId(), o.getExternalId(), o.getName(), o.getFulfillmentStatus(), o.getCancelledAt(), items.findByOrderId(o.getId()).stream()
                        .map(i -> new OrderLookup.Line(i.getId(), i.getExternalId(), i.getVariantId(), i.getTitle(), i.getVariantTitle(), i.getSku(),
                                i.getCurrentQuantity()))
                        .toList()));
    }

    // ---------------------------------------------------------------- SalesStatistics

    @Override
    @Transactional(readOnly = true)
    public List<StoreSales> byStore(UUID companyId, Instant from, Instant to) {
        return orders.stats(companyId, from, to).stream().map(s -> {
            BigDecimal aov = s.getOrders() == 0 ? BigDecimal.ZERO
                    : s.getRevenue().divide(BigDecimal.valueOf(s.getOrders()), 2, RoundingMode.HALF_UP);
            double refundRate = s.getOrders() == 0 ? 0 : Math.round(1000.0 * s.getRefundedOrders() / s.getOrders()) / 1000.0;
            return new StoreSales(s.getStoreId(), s.getCurrency(), s.getOrders(), s.getRevenue(), s.getRefunded(), s.getRefundedOrders(),
                    aov, refundRate);
        }).toList();
    }

    // ----------------------------------------------------------------

    private java.util.function.Function<SalesOrder, OrderRow> rowMapper(UUID companyId, List<SalesOrder> list) {
        Map<UUID, StoreDirectory.StoreInfo> storeIdx = stores.findAll(companyId,
                list.stream().map(SalesOrder::getStoreId).collect(Collectors.toSet()));
        Map<UUID, String> names = customers.names(companyId,
                list.stream().map(SalesOrder::getCustomerId).filter(java.util.Objects::nonNull).collect(Collectors.toSet()));
        return o -> {
            var s = storeIdx.get(o.getStoreId());
            return new OrderRow(o.getId(), o.getStoreId(), s == null ? null : s.name(), o.getName(), o.getCustomerId(),
                    o.getCustomerId() == null ? null : names.get(o.getCustomerId()), o.getEmail(), o.getFinancialStatus(),
                    o.getFulfillmentStatus(), o.getCurrency(), o.getTotalPrice(), o.getTotalRefunded(), o.getItemCount(),
                    o.getPlacedAt(), o.getCancelledAt());
        };
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
