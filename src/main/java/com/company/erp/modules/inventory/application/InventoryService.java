package com.company.erp.modules.inventory.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.inventory.InventoryLedger;
import com.company.erp.modules.inventory.domain.InventoryBalance;
import com.company.erp.modules.inventory.domain.StockDocument;
import com.company.erp.modules.inventory.domain.StockDocumentLine;
import com.company.erp.modules.inventory.domain.StockMovement;
import com.company.erp.modules.inventory.domain.Warehouse;
import com.company.erp.modules.inventory.repository.InventoryBalanceRepository;
import com.company.erp.modules.inventory.repository.StockDocumentLineRepository;
import com.company.erp.modules.inventory.repository.StockDocumentRepository;
import com.company.erp.modules.inventory.repository.StockMovementRepository;
import com.company.erp.modules.inventory.repository.WarehouseRepository;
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
 * Stock documents, stock counts, balances, ledger queries and valuation. Every document is created and posted in
 * one transaction (all lines or nothing); COUNT documents are drafts until posted. Clients may send a
 * {@code requestId}: retrying the same request returns the first document instead of posting twice.
 */
@Service
public class InventoryService implements InventoryLedger {

    public record LineInput(UUID variantId, int quantity, BigDecimal unitCost, String note) {
    }

    public record DocumentCommand(StockDocument.Type type, UUID warehouseId, UUID targetWarehouseId, String reason, String requestId,
            List<LineInput> lines) {
    }

    public record CountLineInput(UUID variantId, int counted, String note) {
    }

    public record DocumentRow(UUID id, String number, String type, String status, UUID warehouseId, String warehouseCode,
            UUID targetWarehouseId, String targetWarehouseCode, String reason, String referenceType, UUID referenceId, int lineCount,
            int units, Instant postedAt, Instant createdAt) {
    }

    public record DocumentLineView(UUID variantId, String variantLabel, String sku, String unit, int quantity, Integer expectedQuantity,
            BigDecimal unitCost, String note) {
    }

    public record MovementView(UUID id, Instant occurredAt, String type, UUID warehouseId, String warehouseCode, UUID variantId,
            String variantLabel, String sku, int quantity, BigDecimal unitCost, int onHandAfter, BigDecimal avgCostAfter,
            UUID documentId) {
    }

    public record DocumentDetail(DocumentRow document, List<DocumentLineView> lines, List<MovementView> movements, boolean canPost) {
    }

    public record BalanceView(UUID warehouseId, String warehouseCode, UUID variantId, String variantLabel, String sku, String unit,
            int onHand, int reserved, int available, BigDecimal avgCost, BigDecimal value, Integer reorderPoint, boolean low,
            Integer shopifyQuantity) {
    }

    public record WarehouseValue(UUID warehouseId, String warehouseCode, String warehouseName, long skus, long units,
            BigDecimal value, long lowStock) {
    }

    public record Valuation(String currency, BigDecimal totalValue, long lowStock, List<WarehouseValue> warehouses) {
    }

    private final WarehouseService warehouseService;
    private final WarehouseRepository warehouses;
    private final InventoryBalanceRepository balances;
    private final StockDocumentRepository documents;
    private final StockDocumentLineRepository lines;
    private final StockMovementRepository movements;
    private final StockLedger ledger;
    private final ProductCatalog catalog;
    private final CompanyDirectory companies;
    private final DocumentNumbers numbers;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;

    public InventoryService(WarehouseService warehouseService, WarehouseRepository warehouses, InventoryBalanceRepository balances,
            StockDocumentRepository documents, StockDocumentLineRepository lines, StockMovementRepository movements, StockLedger ledger,
            ProductCatalog catalog, CompanyDirectory companies, DocumentNumbers numbers, AccessControl access, AuditPublisher audit,
            Clock clock) {
        this.warehouseService = warehouseService;
        this.warehouses = warehouses;
        this.balances = balances;
        this.documents = documents;
        this.lines = lines;
        this.movements = movements;
        this.ledger = ledger;
        this.catalog = catalog;
        this.companies = companies;
        this.numbers = numbers;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- stock documents

    @Transactional
    public DocumentDetail post(DocumentCommand c) {
        UUID companyId = access.requireCompanyId();
        if (c.type() == null || c.type() == StockDocument.Type.COUNT) {
            throw ErpException.badRequest("INVALID_TYPE", "Use the stock count endpoints for counts");
        }
        Warehouse wh = warehouseService.operable(c.warehouseId(),
                c.type() == StockDocument.Type.ADJUSTMENT ? "inventory:approve" : "inventory:create");
        Optional<StockDocument> replay = replay(companyId, c.requestId());
        if (replay.isPresent()) return detail(replay.get());

        Warehouse target = null;
        if (c.type() == StockDocument.Type.TRANSFER) {
            if (c.targetWarehouseId() == null || c.targetWarehouseId().equals(wh.getId())) {
                throw ErpException.badRequest("INVALID_TARGET", "A transfer needs a different target warehouse");
            }
            target = warehouseService.operable(c.targetWarehouseId(), "inventory:create");
        } else if (c.targetWarehouseId() != null) {
            throw ErpException.badRequest("INVALID_TARGET", "Only transfers have a target warehouse");
        }
        if ((c.type() == StockDocument.Type.ISSUE || c.type() == StockDocument.Type.ADJUSTMENT)
                && (c.reason() == null || c.reason().isBlank())) {
            throw ErpException.badRequest("REASON_REQUIRED", "A reason is required for issues and adjustments");
        }
        List<LineInput> input = validLines(companyId, c.lines(), c.type() == StockDocument.Type.ADJUSTMENT);

        UUID actor = CurrentUser.id();
        StockDocument d = new StockDocument(companyId, numbers.next(companyId, prefix(c.type())), c.type(), wh.getId(),
                target == null ? null : target.getId(), c.reason(), null, null, c.requestId(), actor);
        documents.save(d);
        for (LineInput l : input) {
            StockDocumentLine line = new StockDocumentLine(companyId, d.getId(), l.variantId(), l.quantity(), null, l.unitCost(), l.note());
            String key = "DOC:" + d.getId() + ":" + l.variantId();
            switch (c.type()) {
                case RECEIPT -> line.setUnitCost(ledger.inbound(wh, l.variantId(), l.quantity(), l.unitCost(), StockMovement.Type.RECEIPT,
                        d.getId(), key, actor).unitCost());
                case ISSUE -> line.setUnitCost(ledger.outbound(wh, l.variantId(), l.quantity(), 0, StockMovement.Type.ISSUE, d.getId(),
                        key, actor).unitCost());
                case TRANSFER -> {
                    BigDecimal cost = ledger.outbound(wh, l.variantId(), l.quantity(), 0, StockMovement.Type.TRANSFER_OUT, d.getId(),
                            key + ":OUT", actor).unitCost();
                    ledger.inbound(target, l.variantId(), l.quantity(), cost, StockMovement.Type.TRANSFER_IN, d.getId(), key + ":IN", actor);
                    line.setUnitCost(cost);
                }
                case ADJUSTMENT -> line.setUnitCost(l.quantity() > 0
                        ? ledger.inbound(wh, l.variantId(), l.quantity(), l.unitCost(), StockMovement.Type.ADJUSTMENT, d.getId(), key, actor)
                                .unitCost()
                        : ledger.outbound(wh, l.variantId(), -l.quantity(), 0, StockMovement.Type.ADJUSTMENT, d.getId(), key, actor)
                                .unitCost());
                default -> throw new IllegalStateException();
            }
            lines.save(line);
        }
        d.posted(actor, clock.instant());
        documents.saveAndFlush(d);
        audit.record("inventory." + c.type().name().toLowerCase() + "_posted", "stock_document", d.getId(),
                "Posted " + d.getNumber() + " (" + wh.getCode() + (target == null ? "" : " → " + target.getCode()) + ")",
                Map.of("lines", input.size(), "units", input.stream().mapToInt(l -> Math.abs(l.quantity())).sum()));
        return detail(d);
    }

    @Transactional(readOnly = true)
    public PageResponse<DocumentRow> documents(UUID warehouseId, StockDocument.Type type, StockDocument.Status status, Pageable pageable) {
        Set<UUID> ids = warehouseService.readable("inventory:read");
        var page = documents.search(access.requireCompanyId(), ids == null, ids == null ? WarehouseService.ALL : ids, warehouseId,
                type, status, pageable);
        Map<UUID, Warehouse> whs = warehouseIndex(page.getContent().stream()
                .flatMap(d -> java.util.stream.Stream.of(d.getWarehouseId(), d.getTargetWarehouseId())).toList());
        Map<UUID, List<StockDocumentLine>> ls = new HashMap<>();
        page.getContent().forEach(d -> ls.put(d.getId(), lines.findByDocumentId(d.getId())));
        return PageResponse.of(page, d -> row(d, whs, ls.get(d.getId())));
    }

    @Transactional(readOnly = true)
    public DocumentDetail document(UUID id) {
        StockDocument d = documents.findByIdAndCompanyId(id, access.requireCompanyId())
                .orElseThrow(() -> ErpException.notFound("stock_document"));
        if (!access.has("inventory:read", ScopeType.WAREHOUSE, d.getWarehouseId())
                && (d.getTargetWarehouseId() == null || !access.has("inventory:read", ScopeType.WAREHOUSE, d.getTargetWarehouseId()))) {
            access.require("inventory:read", ScopeType.WAREHOUSE, d.getWarehouseId());
        }
        return detail(d);
    }

    // ---------------------------------------------------------------- stock counts

    /** Opens a count: snapshots the expected (book) quantity of the given variants, or of every stocked variant. */
    @Transactional
    public DocumentDetail openCount(UUID warehouseId, String reason, List<UUID> variantIds) {
        UUID companyId = access.requireCompanyId();
        Warehouse wh = warehouseService.operable(warehouseId, "inventory:create");
        List<InventoryBalance> stocked;
        if (variantIds == null || variantIds.isEmpty()) {
            stocked = balances.search(companyId, true, WarehouseService.ALL, wh.getId(), false, WarehouseService.ALL, false, true,
                    PageRequest.of(0, 5000)).getContent();
        } else {
            requireVariants(companyId, variantIds);
            stocked = new ArrayList<>(balances.findByWarehouseIdAndVariantIdIn(wh.getId(), new HashSet<>(variantIds)));
            Set<UUID> have = stocked.stream().map(InventoryBalance::getVariantId).collect(Collectors.toSet());
            for (UUID v : new java.util.LinkedHashSet<>(variantIds)) {
                if (!have.contains(v)) stocked.add(new InventoryBalance(companyId, wh.getId(), v));
            }
        }
        if (stocked.isEmpty()) throw ErpException.unprocessable("NOTHING_TO_COUNT", "The warehouse has no stocked items; pick variants to count");
        StockDocument d = new StockDocument(companyId, numbers.next(companyId, "CNT"), StockDocument.Type.COUNT, wh.getId(), null, reason,
                null, null, null, CurrentUser.id());
        documents.save(d);
        for (InventoryBalance b : stocked) {
            lines.save(new StockDocumentLine(companyId, d.getId(), b.getVariantId(), b.getOnHand(), b.getOnHand(), null, null));
        }
        documents.flush();
        audit.record("inventory.count_opened", "stock_document", d.getId(), "Opened stock count " + d.getNumber() + " in " + wh.getCode(),
                Map.of("lines", stocked.size()));
        return detail(d);
    }

    @Transactional
    public DocumentDetail recordCount(UUID id, List<CountLineInput> counted) {
        StockDocument d = draftCount(id);
        warehouseService.operable(d.getWarehouseId(), "inventory:create");
        Map<UUID, StockDocumentLine> byVariant = lines.findByDocumentId(d.getId()).stream()
                .collect(Collectors.toMap(StockDocumentLine::getVariantId, l -> l));
        requireVariants(d.getCompanyId(), counted.stream().map(CountLineInput::variantId).toList());
        for (CountLineInput c : counted) {
            if (c.counted() < 0) throw ErpException.badRequest("INVALID_QUANTITY", "Counted quantity cannot be negative");
            StockDocumentLine line = byVariant.get(c.variantId());
            if (line == null) {
                int book = balances.findByWarehouseIdAndVariantId(d.getWarehouseId(), c.variantId()).map(InventoryBalance::getOnHand).orElse(0);
                line = new StockDocumentLine(d.getCompanyId(), d.getId(), c.variantId(), c.counted(), book, null, c.note());
                byVariant.put(c.variantId(), line);
            } else {
                line.count(c.counted(), c.note());
            }
            lines.save(line);
        }
        documents.saveAndFlush(d); // bumps the version: concurrent editors of the same count see a conflict
        return detail(d);
    }

    /** Posts a count: on-hand of every counted variant becomes the counted quantity (ADJUSTMENT movements). */
    @Transactional
    public DocumentDetail postCount(UUID id) {
        StockDocument d = draftCount(id);
        Warehouse wh = warehouseService.operable(d.getWarehouseId(), "inventory:approve");
        UUID actor = CurrentUser.id();
        int adjusted = 0;
        int netUnits = 0;
        for (StockDocumentLine line : lines.findByDocumentId(d.getId())) {
            InventoryBalance b = ledger.lock(wh, line.getVariantId());
            int delta = line.getQuantity() - b.getOnHand();
            String key = "DOC:" + d.getId() + ":" + line.getVariantId();
            if (delta > 0) {
                ledger.inbound(wh, line.getVariantId(), delta, null, StockMovement.Type.ADJUSTMENT, d.getId(), key, actor);
            } else if (delta < 0) {
                ledger.outbound(wh, line.getVariantId(), -delta, 0, StockMovement.Type.ADJUSTMENT, d.getId(), key, actor, true);
            }
            if (delta != 0) {
                adjusted++;
                netUnits += delta;
            }
            line.setUnitCost(b.getAvgCost());
            lines.save(line);
        }
        d.posted(actor, clock.instant());
        documents.saveAndFlush(d);
        audit.record("inventory.count_posted", "stock_document", d.getId(), "Posted stock count " + d.getNumber() + " in " + wh.getCode(),
                Map.of("adjustedLines", adjusted, "netUnits", netUnits));
        return detail(d);
    }

    @Transactional
    public DocumentDetail cancelCount(UUID id) {
        StockDocument d = draftCount(id);
        warehouseService.operable(d.getWarehouseId(), "inventory:create");
        d.cancelled();
        documents.saveAndFlush(d);
        audit.record("inventory.count_cancelled", "stock_document", d.getId(), "Cancelled stock count " + d.getNumber(), Map.of());
        return detail(d);
    }

    // ---------------------------------------------------------------- balances, ledger, valuation

    @Transactional(readOnly = true)
    public PageResponse<BalanceView> balances(UUID warehouseId, String q, UUID variantId, boolean lowOnly, Pageable pageable) {
        UUID companyId = access.requireCompanyId();
        Set<UUID> ids = warehouseService.readable("inventory:read");
        List<UUID> variantFilter = null;
        if (variantId != null) variantFilter = List.of(variantId);
        else if (q != null && !q.isBlank()) variantFilter = catalog.searchVariantIds(companyId, q.trim(), 500);
        if (variantFilter != null && variantFilter.isEmpty()) return PageResponse.of(org.springframework.data.domain.Page.empty(pageable), x -> null);
        var page = balances.search(companyId, ids == null, ids == null ? WarehouseService.ALL : ids, warehouseId, variantFilter != null,
                variantFilter == null ? WarehouseService.ALL : variantFilter, lowOnly, true, pageable);
        List<UUID> vids = page.getContent().stream().map(InventoryBalance::getVariantId).toList();
        Map<UUID, VariantInfo> info = catalog.variants(companyId, vids);
        Map<UUID, Integer> shopify = catalog.storeInventory(companyId, vids);
        Map<UUID, Warehouse> whs = warehouseIndex(page.getContent().stream().map(InventoryBalance::getWarehouseId).toList());
        return PageResponse.of(page, b -> {
            VariantInfo v = info.get(b.getVariantId());
            Warehouse w = whs.get(b.getWarehouseId());
            boolean low = b.getReorderPoint() != null && b.available() <= b.getReorderPoint();
            BigDecimal value = b.getOnHand() > 0 ? b.getAvgCost().multiply(BigDecimal.valueOf(b.getOnHand())).setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(2);
            return new BalanceView(b.getWarehouseId(), w == null ? null : w.getCode(), b.getVariantId(), v == null ? null : v.label(),
                    v == null ? null : v.sku(), v == null ? null : v.unit(), b.getOnHand(), b.getReserved(), b.available(), b.getAvgCost(),
                    value, b.getReorderPoint(), low, shopify.get(b.getVariantId()));
        });
    }

    @Transactional
    public BalanceView setReorderPoint(UUID warehouseId, UUID variantId, Integer reorderPoint) {
        UUID companyId = access.requireCompanyId();
        Warehouse wh = warehouseService.load(warehouseId);
        access.require("warehouse:update", ScopeType.WAREHOUSE, wh.getId());
        requireVariants(companyId, List.of(variantId));
        if (reorderPoint != null && reorderPoint < 0) throw ErpException.badRequest("INVALID_QUANTITY", "Reorder point cannot be negative");
        InventoryBalance b = ledger.lock(wh, variantId);
        b.setReorderPoint(reorderPoint);
        balances.saveAndFlush(b);
        audit.record("inventory.reorder_point_set", "warehouse", wh.getId(), "Set reorder point in " + wh.getCode(),
                reorderPoint == null ? Map.of("variantId", variantId) : Map.of("variantId", variantId, "reorderPoint", reorderPoint));
        return balances(wh.getId(), null, variantId, false, PageRequest.of(0, 1)).items().getFirst();
    }

    @Transactional(readOnly = true)
    public PageResponse<MovementView> movements(UUID warehouseId, UUID variantId, StockMovement.Type type, Instant from, Instant to,
            Pageable pageable) {
        UUID companyId = access.requireCompanyId();
        Set<UUID> ids = warehouseService.readable("inventory:read");
        Instant end = to == null ? clock.instant().plusSeconds(1) : to;
        Instant start = from == null ? end.minus(Duration.ofDays(90)) : from;
        var page = movements.search(companyId, ids == null, ids == null ? WarehouseService.ALL : ids, warehouseId, variantId, type, start,
                end, pageable);
        return PageResponse.of(page, movementMapper(companyId, page.getContent()));
    }

    @Transactional(readOnly = true)
    public byte[] exportBalances(UUID warehouseId, boolean lowOnly) {
        access.require("inventory:export");
        Csv csv = new Csv().row("warehouse", "sku", "item", "unit", "on_hand", "reserved", "available", "avg_cost", "value",
                "reorder_point", "shopify_quantity");
        int page = 0;
        PageResponse<BalanceView> p;
        do {
            p = balances(warehouseId, null, null, lowOnly, PageRequest.of(page++, 100, Sort.by("warehouseId", "variantId")));
            for (BalanceView b : p.items()) {
                csv.row(b.warehouseCode(), b.sku(), b.variantLabel(), b.unit(), b.onHand(), b.reserved(), b.available(), b.avgCost(),
                        b.value(), b.reorderPoint(), b.shopifyQuantity());
            }
        } while (page < p.totalPages());
        audit.record("inventory.exported", "inventory", null, "Exported stock balances", Map.of());
        return csv.bytes();
    }

    /** Stock value per warehouse in the company base currency (positive stock only, moving average cost). */
    @Transactional(readOnly = true)
    public Valuation valuation() {
        UUID companyId = access.requireCompanyId();
        Set<UUID> ids = warehouseService.readable("inventory:read");
        Map<UUID, Warehouse> whs = warehouses.findByCompanyIdOrderByCodeAsc(companyId).stream()
                .collect(Collectors.toMap(Warehouse::getId, w -> w, (a, b) -> a, LinkedHashMap::new));
        List<WarehouseValue> rows = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        long low = 0;
        for (var v : balances.valuation(companyId)) {
            if (ids != null && !ids.contains(v.getWarehouseId())) continue;
            Warehouse w = whs.get(v.getWarehouseId());
            BigDecimal value = v.getStockValue().setScale(2, RoundingMode.HALF_UP);
            rows.add(new WarehouseValue(v.getWarehouseId(), w == null ? null : w.getCode(), w == null ? null : w.getName(), v.getSkus(),
                    v.getUnits(), value, v.getLowStock()));
            total = total.add(value);
            low += v.getLowStock();
        }
        rows.sort(java.util.Comparator.comparing(WarehouseValue::warehouseCode, java.util.Comparator.nullsLast(String::compareTo)));
        String currency = companies.findById(companyId).map(CompanyDirectory.CompanySummary::baseCurrency).orElse("VND");
        return new Valuation(currency, total, low, rows);
    }

    // ---------------------------------------------------------------- InventoryLedger (procurement)

    @Override
    @Transactional(readOnly = true)
    public Optional<WarehouseRef> warehouse(UUID companyId, UUID warehouseId) {
        return warehouses.findByIdAndCompanyId(warehouseId, companyId).map(InventoryService::ref);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, WarehouseRef> warehouses(UUID companyId, Collection<UUID> warehouseIds) {
        if (warehouseIds == null || warehouseIds.isEmpty()) return Map.of();
        return warehouses.findByCompanyIdAndIdIn(companyId, Set.copyOf(warehouseIds)).stream()
                .collect(Collectors.toMap(Warehouse::getId, InventoryService::ref));
    }

    @Override
    @Transactional
    public PostedDocument receive(UUID companyId, UUID actorId, UUID warehouseId, String requestKey, UUID purchaseOrderId, String reason,
            List<ReceiptLine> receiptLines) {
        Optional<StockDocument> replay = replay(companyId, requestKey);
        if (replay.isPresent()) return new PostedDocument(replay.get().getId(), replay.get().getNumber(), true);
        Warehouse wh = warehouses.findByIdAndCompanyId(warehouseId, companyId).orElseThrow(() -> ErpException.notFound("warehouse"));
        if (!wh.isActive()) throw ErpException.unprocessable("WAREHOUSE_INACTIVE", "Warehouse " + wh.getCode() + " is inactive");
        StockDocument d = new StockDocument(companyId, numbers.next(companyId, prefix(StockDocument.Type.RECEIPT)), StockDocument.Type.RECEIPT,
                wh.getId(), null, reason, StockDocument.ReferenceType.PURCHASE_ORDER, purchaseOrderId, requestKey, actorId);
        documents.save(d);
        for (ReceiptLine l : receiptLines) {
            ledger.inbound(wh, l.variantId(), l.quantity(), l.unitCost(), StockMovement.Type.RECEIPT, d.getId(),
                    "DOC:" + d.getId() + ":" + l.variantId(), actorId);
            lines.save(new StockDocumentLine(companyId, d.getId(), l.variantId(), l.quantity(), null,
                    l.unitCost().setScale(InventoryBalance.COST_SCALE, RoundingMode.HALF_UP), null));
        }
        d.posted(actorId, clock.instant());
        documents.saveAndFlush(d);
        return new PostedDocument(d.getId(), d.getNumber(), false);
    }

    // ---------------------------------------------------------------- shared with FulfillmentService

    StockDocument newDocument(UUID companyId, StockDocument.Type type, Warehouse wh, String reason, StockDocument.ReferenceType refType,
            UUID refId, String requestId, UUID actor) {
        StockDocument d = new StockDocument(companyId, numbers.next(companyId, prefix(type)), type, wh.getId(), null, reason, refType, refId,
                requestId, actor);
        return documents.save(d);
    }

    Optional<StockDocument> replay(UUID companyId, String requestId) {
        if (requestId == null || requestId.isBlank()) return Optional.empty();
        return documents.findByCompanyIdAndRequestId(companyId, requestId.trim());
    }

    DocumentDetail detail(StockDocument d) {
        List<StockDocumentLine> ls = lines.findByDocumentId(d.getId());
        Map<UUID, Warehouse> whs = warehouseIndex(java.util.Arrays.asList(d.getWarehouseId(), d.getTargetWarehouseId()));
        Map<UUID, VariantInfo> info = catalog.variants(d.getCompanyId(), ls.stream().map(StockDocumentLine::getVariantId).toList());
        List<DocumentLineView> lineViews = ls.stream().map(l -> {
            VariantInfo v = info.get(l.getVariantId());
            return new DocumentLineView(l.getVariantId(), v == null ? null : v.label(), v == null ? null : v.sku(),
                    v == null ? null : v.unit(), l.getQuantity(), l.getExpectedQuantity(), l.getUnitCost(), l.getNote());
        }).sorted(java.util.Comparator.comparing(DocumentLineView::variantLabel, java.util.Comparator.nullsLast(String::compareTo))).toList();
        List<StockMovement> ms = movements.findByDocumentIdOrderByOccurredAtAsc(d.getId());
        boolean canPost = d.getStatus() == StockDocument.Status.DRAFT
                && access.has("inventory:approve", ScopeType.WAREHOUSE, d.getWarehouseId());
        return new DocumentDetail(row(d, whs, ls), lineViews, ms.stream().map(movementMapper(d.getCompanyId(), ms)).toList(), canPost);
    }

    // ----------------------------------------------------------------

    private StockDocument draftCount(UUID id) {
        StockDocument d = documents.findByIdAndCompanyId(id, access.requireCompanyId())
                .orElseThrow(() -> ErpException.notFound("stock_document"));
        if (d.getType() != StockDocument.Type.COUNT) throw ErpException.notFound("stock_count");
        if (d.getStatus() != StockDocument.Status.DRAFT) {
            throw ErpException.unprocessable("COUNT_CLOSED", "The stock count is already " + d.getStatus().name().toLowerCase());
        }
        return d;
    }

    private List<LineInput> validLines(UUID companyId, List<LineInput> in, boolean signed) {
        if (in == null || in.isEmpty()) throw ErpException.badRequest("LINES_REQUIRED", "At least one line is required");
        Set<UUID> seen = new HashSet<>();
        for (LineInput l : in) {
            if (l.variantId() == null) throw ErpException.badRequest("INVALID_VARIANT", "Variant is required");
            if (!seen.add(l.variantId())) throw ErpException.badRequest("DUPLICATE_LINE", "Each variant may appear once per document");
            if (signed ? l.quantity() == 0 : l.quantity() <= 0) {
                throw ErpException.badRequest("INVALID_QUANTITY", signed ? "Quantity cannot be zero" : "Quantity must be positive");
            }
            if (l.unitCost() != null && l.unitCost().signum() < 0) throw ErpException.badRequest("INVALID_COST", "Unit cost cannot be negative");
        }
        requireVariants(companyId, seen);
        return in;
    }

    private void requireVariants(UUID companyId, Collection<UUID> variantIds) {
        Set<UUID> wanted = new HashSet<>(variantIds);
        if (catalog.variants(companyId, wanted).size() != wanted.size()) {
            throw ErpException.badRequest("INVALID_VARIANT", "Unknown product variant");
        }
    }

    private Map<UUID, Warehouse> warehouseIndex(Collection<UUID> ids) {
        Set<UUID> s = ids.stream().filter(x -> x != null).collect(Collectors.toSet());
        if (s.isEmpty()) return Map.of();
        return warehouses.findByCompanyIdAndIdIn(access.requireCompanyId(), s).stream().collect(Collectors.toMap(Warehouse::getId, w -> w));
    }

    private java.util.function.Function<StockMovement, MovementView> movementMapper(UUID companyId, List<StockMovement> ms) {
        Map<UUID, VariantInfo> info = catalog.variants(companyId, ms.stream().map(StockMovement::getVariantId).collect(Collectors.toSet()));
        Map<UUID, Warehouse> whs = warehouseIndex(ms.stream().map(StockMovement::getWarehouseId).toList());
        return m -> {
            VariantInfo v = info.get(m.getVariantId());
            Warehouse w = whs.get(m.getWarehouseId());
            return new MovementView(m.getId(), m.getOccurredAt(), m.getType().name(), m.getWarehouseId(), w == null ? null : w.getCode(),
                    m.getVariantId(), v == null ? null : v.label(), v == null ? null : v.sku(), m.getQuantity(), m.getUnitCost(),
                    m.getOnHandAfter(), m.getAvgCostAfter(), m.getDocumentId());
        };
    }

    private static DocumentRow row(StockDocument d, Map<UUID, Warehouse> whs, List<StockDocumentLine> ls) {
        Warehouse w = whs.get(d.getWarehouseId());
        Warehouse t = d.getTargetWarehouseId() == null ? null : whs.get(d.getTargetWarehouseId());
        List<StockDocumentLine> safe = ls == null ? List.of() : ls;
        return new DocumentRow(d.getId(), d.getNumber(), d.getType().name(), d.getStatus().name(), d.getWarehouseId(),
                w == null ? null : w.getCode(), d.getTargetWarehouseId(), t == null ? null : t.getCode(), d.getReason(),
                d.getReferenceType() == null ? null : d.getReferenceType().name(), d.getReferenceId(), safe.size(),
                safe.stream().mapToInt(l -> Math.abs(l.getQuantity())).sum(), d.getPostedAt(), d.getCreatedAt());
    }

    private static String prefix(StockDocument.Type type) {
        return switch (type) {
            case RECEIPT -> "GRN";
            case ISSUE -> "GIN";
            case TRANSFER -> "TRF";
            case ADJUSTMENT -> "ADJ";
            case COUNT -> "CNT";
        };
    }

    private static WarehouseRef ref(Warehouse w) {
        return new WarehouseRef(w.getId(), w.getCode(), w.getName(), w.isActive());
    }

}
