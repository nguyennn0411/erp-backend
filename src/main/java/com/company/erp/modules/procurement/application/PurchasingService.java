package com.company.erp.modules.procurement.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.identity.UserDirectory;
import com.company.erp.modules.inventory.InventoryLedger;
import com.company.erp.modules.inventory.InventoryLedger.ReceiptLine;
import com.company.erp.modules.inventory.InventoryLedger.WarehouseRef;
import com.company.erp.modules.organization.OrganizationDirectory;
import com.company.erp.modules.procurement.domain.PurchaseOrder;
import com.company.erp.modules.procurement.domain.PurchaseOrderLine;
import com.company.erp.modules.procurement.domain.PurchasePayment;
import com.company.erp.modules.procurement.domain.PurchaseReceipt;
import com.company.erp.modules.procurement.domain.PurchaseRequest;
import com.company.erp.modules.procurement.domain.PurchaseRequestLine;
import com.company.erp.modules.procurement.domain.Supplier;
import com.company.erp.modules.procurement.domain.SupplierProduct;
import com.company.erp.modules.procurement.repository.PurchaseOrderLineRepository;
import com.company.erp.modules.procurement.repository.PurchaseOrderRepository;
import com.company.erp.modules.procurement.repository.PurchasePaymentRepository;
import com.company.erp.modules.procurement.repository.PurchaseReceiptRepository;
import com.company.erp.modules.procurement.repository.PurchaseRequestLineRepository;
import com.company.erp.modules.procurement.repository.PurchaseRequestRepository;
import com.company.erp.modules.procurement.repository.SupplierProductRepository;
import com.company.erp.modules.procurement.repository.SupplierRepository;
import com.company.erp.modules.procurement.repository.SupplierReviewRepository;
import com.company.erp.modules.products.ProductCatalog;
import com.company.erp.modules.products.ProductCatalog.VariantInfo;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.export.Csv;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.persistence.DocumentNumbers;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.ScopeType;

/**
 * Purchase Request → Approval → Purchase Order → Receiving → Payment Tracking → Completion. Each transition checks
 * the current status, the caller's permission and (for approvals) segregation of duties, and is audited.
 */
@Service
public class PurchasingService {

    // ---------------------------------------------------------------- API records

    public record RequestLineInput(UUID variantId, int quantity, BigDecimal estimatedUnitPrice, UUID supplierId, String note) {
    }

    public record RequestInput(UUID departmentId, UUID warehouseId, LocalDate neededBy, String reason, List<RequestLineInput> lines) {
    }

    public record RequestRow(UUID id, String number, String status, UUID requesterId, String requesterName, UUID warehouseId,
            String warehouseCode, LocalDate neededBy, String reason, int lineCount, int units, UUID purchaseOrderId, Instant createdAt) {
    }

    public record RequestLineView(UUID id, UUID variantId, String variantLabel, String sku, String unit, int quantity,
            BigDecimal estimatedUnitPrice, UUID supplierId, String supplierName, String note) {
    }

    public record RequestDetail(RequestRow request, UUID departmentId, String departmentName, Instant submittedAt, UUID decidedBy,
            String decidedByName, Instant decidedAt, String decisionNote, List<RequestLineView> lines, String purchaseOrderNumber,
            boolean canEdit, boolean canDecide, boolean canOrder, long version) {
    }

    public record OrderLineInput(UUID variantId, int quantity, BigDecimal unitPrice) {
    }

    public record OrderInput(UUID supplierId, UUID warehouseId, String currency, LocalDate expectedDate, String notes,
            List<OrderLineInput> lines) {
    }

    public record OrderRow(UUID id, String number, String status, String paymentStatus, UUID supplierId, String supplierCode,
            String supplierName, UUID warehouseId, String warehouseCode, String currency, BigDecimal total, BigDecimal paidAmount,
            BigDecimal outstanding, LocalDate expectedDate, Instant orderedAt, Instant createdAt) {
    }

    public record OrderLineView(UUID id, UUID variantId, String variantLabel, String sku, String unit, int quantity,
            int receivedQuantity, int remaining, BigDecimal unitPrice, BigDecimal lineTotal) {
    }

    public record ReceiptView(UUID id, UUID stockDocumentId, BigDecimal exchangeRate, String receivedByName, Instant receivedAt) {
    }

    public record PaymentView(UUID id, BigDecimal amount, LocalDate paidOn, String method, String reference, String note,
            String recordedByName, Instant createdAt) {
    }

    public record OrderDetail(OrderRow order, UUID requestId, String requestNumber, String notes, List<OrderLineView> lines,
            List<ReceiptView> receipts, List<PaymentView> payments, String baseCurrency, boolean reviewed, boolean canEdit,
            boolean canReceive, boolean canPay, long version) {
    }

    public record ReceiveLine(UUID lineId, int quantity) {
    }

    public record ReceiveCommand(String requestId, BigDecimal exchangeRate, List<ReceiveLine> lines) {
    }

    public record PaymentCommand(BigDecimal amount, LocalDate paidOn, PurchasePayment.Method method, String reference, String note) {
    }

    public record CurrencyTotal(String currency, long orders, BigDecimal amount) {
    }

    public record SupplierSpend(UUID supplierId, String supplierName, String currency, long orders, BigDecimal amount) {
    }

    public record Dashboard(long requestsPendingApproval, long requestsApproved, Map<String, Long> ordersByStatus,
            List<CurrencyTotal> payables, List<SupplierSpend> topSuppliers, List<OrderRow> recentOrders) {
    }

    private final PurchaseRequestRepository requests;
    private final PurchaseRequestLineRepository requestLines;
    private final PurchaseOrderRepository orders;
    private final PurchaseOrderLineRepository orderLines;
    private final PurchaseReceiptRepository receipts;
    private final PurchasePaymentRepository payments;
    private final SupplierRepository suppliers;
    private final SupplierProductRepository offers;
    private final SupplierReviewRepository reviews;
    private final InventoryLedger inventory;
    private final ProductCatalog catalog;
    private final CompanyDirectory companies;
    private final OrganizationDirectory organization;
    private final UserDirectory users;
    private final DocumentNumbers numbers;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;

    public PurchasingService(PurchaseRequestRepository requests, PurchaseRequestLineRepository requestLines, PurchaseOrderRepository orders,
            PurchaseOrderLineRepository orderLines, PurchaseReceiptRepository receipts, PurchasePaymentRepository payments,
            SupplierRepository suppliers, SupplierProductRepository offers, SupplierReviewRepository reviews, InventoryLedger inventory, ProductCatalog catalog,
            CompanyDirectory companies, OrganizationDirectory organization, UserDirectory users, DocumentNumbers numbers,
            AccessControl access, AuditPublisher audit, Clock clock) {
        this.requests = requests;
        this.requestLines = requestLines;
        this.orders = orders;
        this.orderLines = orderLines;
        this.receipts = receipts;
        this.payments = payments;
        this.suppliers = suppliers;
        this.offers = offers;
        this.reviews = reviews;
        this.inventory = inventory;
        this.catalog = catalog;
        this.companies = companies;
        this.organization = organization;
        this.users = users;
        this.numbers = numbers;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    // ================================================================ purchase requests

    /** purchase_request:read sees every request; requesters see their own. */
    @Transactional(readOnly = true)
    public PageResponse<RequestRow> requests(PurchaseRequest.Status status, String q, boolean mine, Pageable pageable) {
        UUID companyId = access.requireCompanyId();
        UUID requester = null;
        if (mine || !access.has("purchase_request:read")) {
            if (!access.has("purchase_request:read")) access.require("purchase_request:create");
            requester = CurrentUser.id();
        }
        var page = requests.search(companyId, requester, status, q == null || q.isBlank() ? null : q.trim(), pageable);
        Map<UUID, List<PurchaseRequestLine>> ls = requestLines.findByRequestIdIn(page.getContent().stream().map(PurchaseRequest::getId).toList())
                .stream().collect(Collectors.groupingBy(PurchaseRequestLine::getRequestId));
        Map<UUID, WarehouseRef> whs = inventory.warehouses(companyId, page.getContent().stream().map(PurchaseRequest::getWarehouseId).toList());
        Map<UUID, String> names = userNames(page.getContent().stream().map(PurchaseRequest::getRequesterId).toList());
        return PageResponse.of(page, r -> requestRow(r, ls.getOrDefault(r.getId(), List.of()), whs, names));
    }

    @Transactional(readOnly = true)
    public RequestDetail request(UUID id) {
        PurchaseRequest r = loadRequest(id);
        if (!r.getRequesterId().equals(CurrentUser.id())) access.require("purchase_request:read");
        return requestDetail(r);
    }

    @Transactional
    public RequestDetail createRequest(RequestInput in) {
        access.require("purchase_request:create");
        UUID companyId = access.requireCompanyId();
        PurchaseRequest r = new PurchaseRequest(companyId, numbers.next(companyId, "PR"), CurrentUser.id());
        applyRequest(r, in);
        audit.record("purchase_request.created", "purchase_request", r.getId(), "Created purchase request " + r.getNumber(),
                Map.of("lines", in.lines().size()));
        return requestDetail(r);
    }

    @Transactional
    public RequestDetail updateRequest(UUID id, RequestInput in, Long version) {
        PurchaseRequest r = loadRequest(id);
        requireOwnerOrManager(r);
        checkVersion(version, r.getVersion());
        applyRequest(r, in);
        audit.record("purchase_request.updated", "purchase_request", r.getId(), "Updated purchase request " + r.getNumber(), Map.of());
        return requestDetail(r);
    }

    @Transactional
    public RequestDetail submitRequest(UUID id) {
        PurchaseRequest r = lockRequest(id);
        requireOwnerOrManager(r);
        if (requestLines.findByRequestId(r.getId()).isEmpty()) throw ErpException.unprocessable("LINES_REQUIRED", "The request has no lines");
        r.submit(clock.instant());
        requests.saveAndFlush(r);
        audit.record("purchase_request.submitted", "purchase_request", r.getId(), "Submitted purchase request " + r.getNumber(), Map.of());
        return requestDetail(r);
    }

    /** Approve / reject. Requesters cannot decide their own request (segregation of duties). */
    @Transactional
    public RequestDetail decideRequest(UUID id, boolean approve, String note) {
        access.require("purchase_request:approve");
        PurchaseRequest r = lockRequest(id);
        if (r.getRequesterId().equals(CurrentUser.id())) {
            throw ErpException.forbidden("SELF_APPROVAL_FORBIDDEN", "You cannot approve or reject your own purchase request");
        }
        if (!approve && (note == null || note.isBlank())) throw ErpException.badRequest("NOTE_REQUIRED", "A reason is required to reject");
        r.decide(approve, CurrentUser.id(), clock.instant(), note);
        requests.saveAndFlush(r);
        audit.record(approve ? "purchase_request.approved" : "purchase_request.rejected", "purchase_request", r.getId(),
                (approve ? "Approved" : "Rejected") + " purchase request " + r.getNumber(), note == null ? Map.of() : Map.of("note", note));
        return requestDetail(r);
    }

    @Transactional
    public RequestDetail cancelRequest(UUID id) {
        PurchaseRequest r = lockRequest(id);
        requireOwnerOrManager(r);
        r.cancel();
        requests.saveAndFlush(r);
        audit.record("purchase_request.cancelled", "purchase_request", r.getId(), "Cancelled purchase request " + r.getNumber(), Map.of());
        return requestDetail(r);
    }

    /**
     * Creates the purchase order (DRAFT) for an approved request. Line prices: the supplier's price list when it is
     * in the order currency, else the requester's estimate, else zero (to be completed on the draft).
     */
    @Transactional
    public OrderDetail orderFromRequest(UUID requestId, UUID supplierId) {
        access.require("purchase_order:create");
        PurchaseRequest r = lockRequest(requestId);
        if (r.getStatus() != PurchaseRequest.Status.APPROVED) {
            throw ErpException.unprocessable("INVALID_STATUS", "Only approved requests can be ordered");
        }
        Supplier s = activeSupplier(supplierId);
        Map<UUID, SupplierProduct> priceList = offers.findBySupplierIdOrderByCreatedAtAsc(s.getId()).stream()
                .collect(Collectors.toMap(SupplierProduct::getVariantId, o -> o));
        List<OrderLineInput> lines = requestLines.findByRequestId(r.getId()).stream().map(l -> {
            SupplierProduct offer = priceList.get(l.getVariantId());
            BigDecimal price = offer != null && offer.getCurrency().equals(s.getCurrency()) ? offer.getUnitPrice()
                    : l.getEstimatedUnitPrice() != null ? l.getEstimatedUnitPrice() : BigDecimal.ZERO;
            return new OrderLineInput(l.getVariantId(), l.getQuantity(), price);
        }).toList();
        PurchaseOrder po = new PurchaseOrder(r.getCompanyId(), numbers.next(r.getCompanyId(), "PO"), r.getId(), CurrentUser.id());
        applyOrder(po, new OrderInput(s.getId(), r.getWarehouseId(), s.getCurrency(), r.getNeededBy(), "Từ đề nghị " + r.getNumber(), lines));
        r.ordered(po.getId());
        requests.saveAndFlush(r);
        audit.record("purchase_request.ordered", "purchase_request", r.getId(),
                "Created purchase order " + po.getNumber() + " from " + r.getNumber(), Map.of("purchaseOrderId", po.getId()));
        audit.record("purchase_order.created", "purchase_order", po.getId(), "Created purchase order " + po.getNumber(),
                Map.of("requestId", r.getId(), "supplier", s.getCode()));
        return orderDetail(po);
    }

    // ================================================================ purchase orders

    @Transactional(readOnly = true)
    public PageResponse<OrderRow> orders(UUID supplierId, UUID warehouseId, PurchaseOrder.Status status,
            PurchaseOrder.PaymentStatus paymentStatus, String q, Pageable pageable) {
        access.require("purchase_order:read");
        UUID companyId = access.requireCompanyId();
        var page = orders.search(companyId, supplierId, warehouseId, status, paymentStatus, q == null || q.isBlank() ? null : q.trim(),
                pageable);
        var idx = indexes(companyId, page.getContent());
        return PageResponse.of(page, o -> orderRow(o, idx));
    }

    @Transactional(readOnly = true)
    public OrderDetail order(UUID id) {
        access.require("purchase_order:read");
        return orderDetail(loadOrder(id));
    }

    @Transactional
    public OrderDetail createOrder(OrderInput in) {
        access.require("purchase_order:create");
        UUID companyId = access.requireCompanyId();
        PurchaseOrder po = new PurchaseOrder(companyId, numbers.next(companyId, "PO"), null, CurrentUser.id());
        applyOrder(po, in);
        audit.record("purchase_order.created", "purchase_order", po.getId(), "Created purchase order " + po.getNumber(),
                Map.of("total", po.getTotal(), "currency", po.getCurrency()));
        return orderDetail(po);
    }

    @Transactional
    public OrderDetail updateOrder(UUID id, OrderInput in, Long version) {
        access.require("purchase_order:update");
        PurchaseOrder po = lockOrder(id);
        checkVersion(version, po.getVersion());
        po.requireStatus(PurchaseOrder.Status.DRAFT);
        if (po.getRequestId() != null && !po.getWarehouseId().equals(in.warehouseId())) {
            throw ErpException.unprocessable("WAREHOUSE_FIXED", "The destination comes from the approved purchase request");
        }
        applyOrder(po, in);
        audit.record("purchase_order.updated", "purchase_order", po.getId(), "Updated purchase order " + po.getNumber(),
                Map.of("total", po.getTotal()));
        return orderDetail(po);
    }

    /** Sends the order to the supplier: from here on lines and prices are frozen. */
    @Transactional
    public OrderDetail placeOrder(UUID id) {
        access.require("purchase_order:update");
        PurchaseOrder po = lockOrder(id);
        activeSupplier(po.getSupplierId());
        if (orderLines.findByOrderId(po.getId()).stream().anyMatch(l -> l.getUnitPrice().signum() == 0)) {
            throw ErpException.unprocessable("PRICE_REQUIRED", "Every line needs a unit price before the order is placed");
        }
        po.place(CurrentUser.id(), clock.instant());
        orders.saveAndFlush(po);
        audit.record("purchase_order.ordered", "purchase_order", po.getId(), "Placed purchase order " + po.getNumber(),
                Map.of("total", po.getTotal(), "currency", po.getCurrency()));
        return orderDetail(po);
    }

    @Transactional
    public OrderDetail cancelOrder(UUID id, String reason) {
        access.require("purchase_order:update");
        PurchaseOrder po = lockOrder(id);
        boolean received = orderLines.findByOrderId(po.getId()).stream().anyMatch(l -> l.getReceivedQuantity() > 0);
        po.cancel(received);
        orders.saveAndFlush(po);
        if (po.getRequestId() != null) {
            requests.lock(po.getRequestId(), po.getCompanyId()).ifPresent(r -> {
                r.orderCancelled();
                requests.saveAndFlush(r);
            });
        }
        audit.record("purchase_order.cancelled", "purchase_order", po.getId(), "Cancelled purchase order " + po.getNumber(),
                reason == null || reason.isBlank() ? Map.of() : Map.of("reason", reason));
        return orderDetail(po);
    }

    /**
     * Receives goods into the order's warehouse. Requires purchase_order:update and inventory:create on that warehouse.
     * Idempotent on {@code requestId}. Stock is valued at line price × exchange rate (order currency → base currency).
     */
    @Transactional
    public OrderDetail receive(UUID id, ReceiveCommand c) {
        access.require("purchase_order:update");
        UUID companyId = access.requireCompanyId();
        if (c.requestId() == null || c.requestId().isBlank()) throw ErpException.badRequest("REQUEST_ID_REQUIRED", "requestId is required");
        String key = "PO:" + id + ":" + c.requestId().trim();
        PurchaseOrder po = lockOrder(id);
        access.require("inventory:create", ScopeType.WAREHOUSE, po.getWarehouseId());
        if (receipts.findByCompanyIdAndRequestId(companyId, key).isPresent()) return orderDetail(po);

        String base = baseCurrency(companyId);
        BigDecimal rate;
        if (po.getCurrency().equals(base)) {
            if (c.exchangeRate() != null && c.exchangeRate().compareTo(BigDecimal.ONE) != 0) {
                throw ErpException.badRequest("INVALID_EXCHANGE_RATE", "The order is in the base currency; the rate must be 1");
            }
            rate = BigDecimal.ONE;
        } else {
            if (c.exchangeRate() == null || c.exchangeRate().signum() <= 0) {
                throw ErpException.badRequest("EXCHANGE_RATE_REQUIRED",
                        "Enter the " + po.getCurrency() + " → " + base + " exchange rate used to value the goods");
            }
            rate = c.exchangeRate();
        }
        Map<UUID, PurchaseOrderLine> lines = orderLines.findByOrderId(po.getId()).stream()
                .collect(Collectors.toMap(PurchaseOrderLine::getId, l -> l));
        List<ReceiveLine> wanted = new ArrayList<>();
        if (c.lines() == null || c.lines().isEmpty()) {
            lines.values().stream().filter(l -> l.remaining() > 0).forEach(l -> wanted.add(new ReceiveLine(l.getId(), l.remaining())));
        } else {
            Set<UUID> seen = new HashSet<>();
            for (ReceiveLine r : c.lines()) {
                if (!seen.add(r.lineId())) throw ErpException.badRequest("DUPLICATE_LINE", "Each line may appear once");
                if (!lines.containsKey(r.lineId())) throw ErpException.badRequest("INVALID_LINE", "The line does not belong to this order");
                if (r.quantity() > 0) wanted.add(r);
            }
        }
        if (wanted.isEmpty()) throw ErpException.unprocessable("NOTHING_TO_RECEIVE", "Nothing left to receive on this order");

        List<ReceiptLine> stock = new ArrayList<>();
        int units = 0;
        for (ReceiveLine r : wanted) {
            PurchaseOrderLine l = lines.get(r.lineId());
            l.receive(r.quantity());
            orderLines.save(l);
            stock.add(new ReceiptLine(l.getVariantId(), r.quantity(), l.getUnitPrice().multiply(rate).setScale(4, RoundingMode.HALF_UP)));
            units += r.quantity();
        }
        po.received(lines.values().stream().allMatch(l -> l.remaining() == 0), clock.instant());
        orders.saveAndFlush(po);
        var doc = inventory.receive(companyId, CurrentUser.id(), po.getWarehouseId(), key, po.getId(), "Nhận hàng " + po.getNumber(), stock);
        receipts.saveAndFlush(new PurchaseReceipt(companyId, po.getId(), doc.id(), rate, key, CurrentUser.id(), clock.instant()));
        audit.record("purchase_order.received", "purchase_order", po.getId(),
                "Received goods for " + po.getNumber() + " (" + doc.number() + ")",
                Map.of("units", units, "status", po.getStatus().name(), "exchangeRate", rate));
        return orderDetail(po);
    }

    @Transactional
    public OrderDetail recordPayment(UUID id, PaymentCommand c) {
        access.require("purchase_order:approve");
        PurchaseOrder po = lockOrder(id);
        if (c.amount() == null) throw ErpException.badRequest("INVALID_AMOUNT", "Amount is required");
        BigDecimal amount = c.amount().setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(c.amount()) != 0) throw ErpException.badRequest("INVALID_AMOUNT", "At most 2 decimals");
        LocalDate paidOn = c.paidOn() == null ? LocalDate.now(clock) : c.paidOn();
        if (paidOn.isAfter(LocalDate.now(clock).plusDays(1))) throw ErpException.badRequest("FUTURE_DATE", "Payment date is in the future");
        po.paid(amount, clock.instant());
        orders.saveAndFlush(po);
        payments.saveAndFlush(new PurchasePayment(po.getCompanyId(), po.getId(), amount, paidOn,
                c.method() == null ? PurchasePayment.Method.BANK_TRANSFER : c.method(), c.reference(), c.note(), CurrentUser.id()));
        audit.record("purchase_order.payment_recorded", "purchase_order", po.getId(), "Recorded payment on " + po.getNumber(),
                Map.of("amount", amount, "currency", po.getCurrency(), "paymentStatus", po.getPaymentStatus().name()));
        if (po.getStatus() == PurchaseOrder.Status.COMPLETED) {
            audit.record("purchase_order.completed", "purchase_order", po.getId(), "Completed purchase order " + po.getNumber(), Map.of());
        }
        return orderDetail(po);
    }

    @Transactional(readOnly = true)
    public byte[] exportOrders(UUID supplierId, PurchaseOrder.Status status) {
        access.require("purchase_order:export");
        UUID companyId = access.requireCompanyId();
        Csv csv = new Csv().row("number", "status", "payment_status", "supplier", "warehouse", "currency", "total", "paid", "outstanding",
                "expected_date", "ordered_at");
        int page = 0;
        org.springframework.data.domain.Page<PurchaseOrder> p;
        do {
            p = orders.search(companyId, supplierId, null, status, null, null, PageRequest.of(page++, 200, Sort.by("createdAt")));
            var idx = indexes(companyId, p.getContent());
            for (PurchaseOrder o : p.getContent()) {
                OrderRow r = orderRow(o, idx);
                csv.row(r.number(), r.status(), r.paymentStatus(), r.supplierName(), r.warehouseCode(), r.currency(), r.total(), r.paidAmount(),
                        r.outstanding(), r.expectedDate(), r.orderedAt());
            }
        } while (page < p.getTotalPages());
        audit.record("purchase_order.exported", "purchase_order", null, "Exported purchase orders", Map.of());
        return csv.bytes();
    }

    // ================================================================ dashboard

    @Transactional(readOnly = true)
    public Dashboard dashboard() {
        if (!access.has("purchase_order:read")) access.require("purchase_request:read");
        UUID companyId = access.requireCompanyId();
        long pending = requests.countByCompanyIdAndStatus(companyId, PurchaseRequest.Status.SUBMITTED);
        long approved = requests.countByCompanyIdAndStatus(companyId, PurchaseRequest.Status.APPROVED);
        if (!access.has("purchase_order:read")) return new Dashboard(pending, approved, Map.of(), List.of(), List.of(), List.of());
        Map<String, Long> byStatus = new java.util.LinkedHashMap<>();
        for (PurchaseOrder.Status s : PurchaseOrder.Status.values()) byStatus.put(s.name(), 0L);
        orders.statusCounts(companyId).forEach(c -> byStatus.put(c.getStatus().name(), c.getCount()));
        List<CurrencyTotal> payables = orders.payables(companyId).stream()
                .map(p -> new CurrencyTotal(p.getCurrency(), p.getOrders(), p.getAmount().setScale(2, RoundingMode.HALF_UP))).toList();
        var spend = orders.spend(companyId, clock.instant().minus(Duration.ofDays(365)), PageRequest.of(0, 5));
        Map<UUID, Supplier> ss = suppliers.findByCompanyIdAndIdIn(companyId,
                spend.stream().map(PurchaseOrderRepository.SupplierSpend::getSupplierId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Supplier::getId, x -> x));
        List<SupplierSpend> top = spend.stream().map(x -> new SupplierSpend(x.getSupplierId(),
                ss.containsKey(x.getSupplierId()) ? ss.get(x.getSupplierId()).getName() : null, x.getCurrency(), x.getOrders(),
                x.getAmount().setScale(2, RoundingMode.HALF_UP))).toList();
        var recent = orders.search(companyId, null, null, null, null, null, PageRequest.of(0, 5, Sort.by(Sort.Direction.DESC, "createdAt")))
                .getContent();
        var idx = indexes(companyId, recent);
        return new Dashboard(pending, approved, byStatus, payables, top, recent.stream().map(o -> orderRow(o, idx)).toList());
    }

    // ================================================================ helpers

    private void applyRequest(PurchaseRequest r, RequestInput in) {
        UUID companyId = r.getCompanyId();
        WarehouseRef wh = inventory.warehouse(companyId, in.warehouseId()).orElseThrow(() -> ErpException.badRequest("INVALID_WAREHOUSE",
                "Unknown warehouse"));
        if (!wh.active()) throw ErpException.unprocessable("WAREHOUSE_INACTIVE", "Warehouse " + wh.code() + " is inactive");
        if (in.departmentId() != null && !organization.departmentExists(companyId, in.departmentId())) {
            throw ErpException.badRequest("INVALID_DEPARTMENT", "Unknown department");
        }
        if (in.lines() == null || in.lines().isEmpty()) throw ErpException.badRequest("LINES_REQUIRED", "At least one line is required");
        Set<UUID> variants = new HashSet<>();
        Set<UUID> supplierIds = new HashSet<>();
        for (RequestLineInput l : in.lines()) {
            if (l.variantId() == null || !variants.add(l.variantId())) {
                throw ErpException.badRequest("DUPLICATE_LINE", "Each variant may appear once per request");
            }
            if (l.quantity() <= 0) throw ErpException.badRequest("INVALID_QUANTITY", "Quantity must be positive");
            if (l.estimatedUnitPrice() != null && l.estimatedUnitPrice().signum() < 0) {
                throw ErpException.badRequest("INVALID_PRICE", "Price cannot be negative");
            }
            if (l.supplierId() != null) supplierIds.add(l.supplierId());
        }
        requireVariants(companyId, variants);
        if (suppliers.findByCompanyIdAndIdIn(companyId, supplierIds).size() != supplierIds.size()) {
            throw ErpException.badRequest("INVALID_SUPPLIER", "Unknown supplier");
        }
        r.edit(in.departmentId(), wh.id(), in.neededBy(), in.reason());
        requests.save(r);
        requestLines.deleteByRequestId(r.getId());
        requestLines.flush();
        for (RequestLineInput l : in.lines()) {
            requestLines.save(new PurchaseRequestLine(companyId, r.getId(), l.variantId(), l.quantity(), l.estimatedUnitPrice(),
                    l.supplierId(), l.note()));
        }
        requests.flush();
    }

    private void applyOrder(PurchaseOrder po, OrderInput in) {
        UUID companyId = po.getCompanyId();
        Supplier s = suppliers.findByIdAndCompanyId(in.supplierId(), companyId)
                .orElseThrow(() -> ErpException.badRequest("INVALID_SUPPLIER", "Unknown supplier"));
        WarehouseRef wh = inventory.warehouse(companyId, in.warehouseId())
                .orElseThrow(() -> ErpException.badRequest("INVALID_WAREHOUSE", "Unknown warehouse"));
        if (!wh.active()) throw ErpException.unprocessable("WAREHOUSE_INACTIVE", "Warehouse " + wh.code() + " is inactive");
        String currency = in.currency() == null || in.currency().isBlank() ? s.getCurrency() : in.currency().trim().toUpperCase();
        if (!currency.matches("[A-Z]{3}")) throw ErpException.badRequest("INVALID_CURRENCY", "Currency must be an ISO 4217 code");
        if (in.lines() == null || in.lines().isEmpty()) throw ErpException.badRequest("LINES_REQUIRED", "At least one line is required");
        Set<UUID> variants = new HashSet<>();
        for (OrderLineInput l : in.lines()) {
            if (l.variantId() == null || !variants.add(l.variantId())) {
                throw ErpException.badRequest("DUPLICATE_LINE", "Each variant may appear once per order");
            }
            if (l.quantity() <= 0) throw ErpException.badRequest("INVALID_QUANTITY", "Quantity must be positive");
            if (l.unitPrice() == null || l.unitPrice().signum() < 0) throw ErpException.badRequest("INVALID_PRICE", "Price cannot be negative");
        }
        requireVariants(companyId, variants);
        po.edit(s.getId(), wh.id(), currency, in.expectedDate(), in.notes());
        orders.save(po);
        orderLines.deleteByOrderId(po.getId());
        orderLines.flush();
        BigDecimal total = BigDecimal.ZERO;
        for (OrderLineInput l : in.lines()) {
            PurchaseOrderLine line = orderLines.save(new PurchaseOrderLine(companyId, po.getId(), l.variantId(), l.quantity(), l.unitPrice()));
            total = total.add(line.getLineTotal());
        }
        po.setTotal(total);
        orders.saveAndFlush(po);
    }

    private void requireVariants(UUID companyId, Set<UUID> ids) {
        if (catalog.variants(companyId, ids).size() != ids.size()) throw ErpException.badRequest("INVALID_VARIANT", "Unknown product variant");
    }

    private Supplier activeSupplier(UUID id) {
        Supplier s = suppliers.findByIdAndCompanyId(id, access.requireCompanyId())
                .orElseThrow(() -> ErpException.badRequest("INVALID_SUPPLIER", "Unknown supplier"));
        if (!s.isActive()) throw ErpException.unprocessable("SUPPLIER_INACTIVE", "Supplier " + s.getCode() + " is inactive");
        return s;
    }

    private void requireOwnerOrManager(PurchaseRequest r) {
        if (!r.getRequesterId().equals(CurrentUser.id())) access.require("purchase_request:manage");
        else access.require("purchase_request:create");
    }

    private PurchaseRequest loadRequest(UUID id) {
        return requests.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("purchase_request"));
    }

    private PurchaseRequest lockRequest(UUID id) {
        return requests.lock(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("purchase_request"));
    }

    private PurchaseOrder loadOrder(UUID id) {
        return orders.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("purchase_order"));
    }

    private PurchaseOrder lockOrder(UUID id) {
        return orders.lock(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("purchase_order"));
    }

    private String baseCurrency(UUID companyId) {
        return companies.findById(companyId).map(CompanyDirectory.CompanySummary::baseCurrency).orElse("VND");
    }

    private Map<UUID, String> userNames(List<UUID> ids) {
        List<UUID> clean = ids.stream().filter(x -> x != null).distinct().toList();
        if (clean.isEmpty()) return Map.of();
        return users.findAllByIds(clean).stream()
                .collect(Collectors.toMap(UserDirectory.UserSummary::id, u -> u.fullName() == null ? u.email() : u.fullName()));
    }

    private RequestRow requestRow(PurchaseRequest r, List<PurchaseRequestLine> ls, Map<UUID, WarehouseRef> whs, Map<UUID, String> names) {
        WarehouseRef w = whs.get(r.getWarehouseId());
        return new RequestRow(r.getId(), r.getNumber(), r.getStatus().name(), r.getRequesterId(), names.get(r.getRequesterId()),
                r.getWarehouseId(), w == null ? null : w.code(), r.getNeededBy(), r.getReason(), ls.size(),
                ls.stream().mapToInt(PurchaseRequestLine::getQuantity).sum(), r.getPurchaseOrderId(), r.getCreatedAt());
    }

    private RequestDetail requestDetail(PurchaseRequest r) {
        UUID companyId = r.getCompanyId();
        List<PurchaseRequestLine> ls = requestLines.findByRequestId(r.getId());
        Map<UUID, VariantInfo> info = catalog.variants(companyId, ls.stream().map(PurchaseRequestLine::getVariantId).toList());
        Map<UUID, Supplier> ss = suppliers.findByCompanyIdAndIdIn(companyId,
                ls.stream().map(PurchaseRequestLine::getSupplierId).filter(x -> x != null).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Supplier::getId, x -> x));
        Map<UUID, String> names = userNames(java.util.Arrays.asList(r.getRequesterId(), r.getDecidedBy()));
        List<RequestLineView> lines = ls.stream().map(l -> {
            VariantInfo v = info.get(l.getVariantId());
            Supplier s = l.getSupplierId() == null ? null : ss.get(l.getSupplierId());
            return new RequestLineView(l.getId(), l.getVariantId(), v == null ? null : v.label(), v == null ? null : v.sku(),
                    v == null ? null : v.unit(), l.getQuantity(), l.getEstimatedUnitPrice(), l.getSupplierId(), s == null ? null : s.getName(),
                    l.getNote());
        }).toList();
        String deptName = r.getDepartmentId() == null ? null : organization.departments(companyId).stream()
                .filter(d -> d.id().equals(r.getDepartmentId())).map(OrganizationDirectory.DepartmentSummary::name).findFirst().orElse(null);
        String poNumber = r.getPurchaseOrderId() == null ? null
                : orders.findByIdAndCompanyId(r.getPurchaseOrderId(), companyId).map(PurchaseOrder::getNumber).orElse(null);
        UUID me = CurrentUser.id();
        boolean owner = r.getRequesterId().equals(me);
        boolean canEdit = r.getStatus() == PurchaseRequest.Status.DRAFT
                && (owner ? access.has("purchase_request:create") : access.has("purchase_request:manage"));
        boolean canDecide = r.getStatus() == PurchaseRequest.Status.SUBMITTED && !owner && access.has("purchase_request:approve");
        boolean canOrder = r.getStatus() == PurchaseRequest.Status.APPROVED && access.has("purchase_order:create");
        return new RequestDetail(requestRow(r, ls, inventory.warehouses(companyId, List.of(r.getWarehouseId())), names), r.getDepartmentId(),
                deptName, r.getSubmittedAt(), r.getDecidedBy(), names.get(r.getDecidedBy()), r.getDecidedAt(), r.getDecisionNote(), lines,
                poNumber, canEdit, canDecide, canOrder, r.getVersion() == null ? 0 : r.getVersion());
    }

    private record Indexes(Map<UUID, Supplier> suppliers, Map<UUID, WarehouseRef> warehouses) {
    }

    private Indexes indexes(UUID companyId, List<PurchaseOrder> list) {
        return new Indexes(suppliers.findByCompanyIdAndIdIn(companyId, list.stream().map(PurchaseOrder::getSupplierId)
                .collect(Collectors.toSet())).stream().collect(Collectors.toMap(Supplier::getId, x -> x)),
                inventory.warehouses(companyId, list.stream().map(PurchaseOrder::getWarehouseId).collect(Collectors.toSet())));
    }

    private static OrderRow orderRow(PurchaseOrder o, Indexes idx) {
        Supplier s = idx.suppliers().get(o.getSupplierId());
        WarehouseRef w = idx.warehouses().get(o.getWarehouseId());
        return new OrderRow(o.getId(), o.getNumber(), o.getStatus().name(), o.getPaymentStatus().name(), o.getSupplierId(),
                s == null ? null : s.getCode(), s == null ? null : s.getName(), o.getWarehouseId(), w == null ? null : w.code(),
                o.getCurrency(), o.getTotal(), o.getPaidAmount(), o.outstanding(), o.getExpectedDate(), o.getOrderedAt(), o.getCreatedAt());
    }

    private OrderDetail orderDetail(PurchaseOrder po) {
        UUID companyId = po.getCompanyId();
        List<PurchaseOrderLine> ls = orderLines.findByOrderId(po.getId());
        Map<UUID, VariantInfo> info = catalog.variants(companyId, ls.stream().map(PurchaseOrderLine::getVariantId).toList());
        List<OrderLineView> lines = ls.stream().map(l -> {
            VariantInfo v = info.get(l.getVariantId());
            return new OrderLineView(l.getId(), l.getVariantId(), v == null ? null : v.label(), v == null ? null : v.sku(),
                    v == null ? null : v.unit(), l.getQuantity(), l.getReceivedQuantity(), l.remaining(), l.getUnitPrice(), l.getLineTotal());
        }).sorted(java.util.Comparator.comparing(OrderLineView::variantLabel, java.util.Comparator.nullsLast(String::compareTo))).toList();
        List<PurchaseReceipt> rs = receipts.findByOrderIdOrderByReceivedAtAsc(po.getId());
        List<PurchasePayment> ps = payments.findByOrderIdOrderByPaidOnAscCreatedAtAsc(po.getId());
        List<UUID> people = new ArrayList<>();
        rs.forEach(r -> people.add(r.getReceivedBy()));
        ps.forEach(p -> people.add(p.getRecordedBy()));
        Map<UUID, String> names = userNames(people);
        String requestNumber = po.getRequestId() == null ? null
                : requests.findByIdAndCompanyId(po.getRequestId(), companyId).map(PurchaseRequest::getNumber).orElse(null);
        boolean open = po.getStatus() == PurchaseOrder.Status.ORDERED || po.getStatus() == PurchaseOrder.Status.PARTIALLY_RECEIVED;
        boolean canReceive = open && access.has("purchase_order:update")
                && access.has("inventory:create", ScopeType.WAREHOUSE, po.getWarehouseId());
        boolean canPay = po.getStatus() != PurchaseOrder.Status.DRAFT && po.getStatus() != PurchaseOrder.Status.CANCELLED
                && po.getStatus() != PurchaseOrder.Status.COMPLETED && po.outstanding().signum() > 0 && access.has("purchase_order:approve");
        return new OrderDetail(orderRow(po, indexes(companyId, List.of(po))), po.getRequestId(), requestNumber, po.getNotes(), lines,
                rs.stream().map(r -> new ReceiptView(r.getId(), r.getStockDocumentId(), r.getExchangeRate(), names.get(r.getReceivedBy()),
                        r.getReceivedAt())).toList(),
                ps.stream().map(p -> new PaymentView(p.getId(), p.getAmount(), p.getPaidOn(), p.getMethod().name(), p.getReference(),
                        p.getNote(), names.get(p.getRecordedBy()), p.getCreatedAt())).toList(),
                baseCurrency(companyId), reviews.existsByPurchaseOrderId(po.getId()), po.getStatus() == PurchaseOrder.Status.DRAFT && access.has("purchase_order:update"),
                canReceive, canPay, po.getVersion() == null ? 0 : po.getVersion());
    }

    private static void checkVersion(Long expected, Long actual) {
        if (expected == null || actual == null || expected.longValue() != actual.longValue()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The record was modified by someone else. Reload and try again.");
        }
    }
}
