package com.company.erp.modules.inventory.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.inventory.application.FulfillmentService;
import com.company.erp.modules.inventory.application.FulfillmentService.OrderFulfillment;
import com.company.erp.modules.inventory.application.FulfillmentService.ShipCommand;
import com.company.erp.modules.inventory.application.FulfillmentService.ShipLine;
import com.company.erp.modules.inventory.application.InventoryService;
import com.company.erp.modules.inventory.application.InventoryService.BalanceView;
import com.company.erp.modules.inventory.application.InventoryService.CountLineInput;
import com.company.erp.modules.inventory.application.InventoryService.DocumentCommand;
import com.company.erp.modules.inventory.application.InventoryService.DocumentDetail;
import com.company.erp.modules.inventory.application.InventoryService.DocumentRow;
import com.company.erp.modules.inventory.application.InventoryService.LineInput;
import com.company.erp.modules.inventory.application.InventoryService.MovementView;
import com.company.erp.modules.inventory.application.InventoryService.Valuation;
import com.company.erp.modules.inventory.application.WarehouseService;
import com.company.erp.modules.inventory.application.WarehouseService.WarehouseCommand;
import com.company.erp.modules.inventory.application.WarehouseService.WarehouseView;
import com.company.erp.modules.inventory.domain.StockDocument;
import com.company.erp.modules.inventory.domain.StockMovement;
import com.company.erp.modules.inventory.domain.Warehouse;
import com.company.erp.shared.export.Csv;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Inventory")
class InventoryController {

    private static final Map<String, String> BALANCE_SORTS = Map.of("onHand", "onHand", "available", "onHand", "updatedAt", "updatedAt");
    private static final Map<String, String> DOC_SORTS = Map.of("createdAt", "createdAt", "number", "number");
    private static final Map<String, String> MOVE_SORTS = Map.of("occurredAt", "occurredAt");

    record WarehouseRequest(@NotBlank @Size(max = 30) @Pattern(regexp = "[A-Za-z0-9_-]+") String code,
            @NotBlank @Size(max = 200) String name, UUID branchId, @Size(max = 500) String address, Warehouse.Status status,
            Boolean allowNegative, Long version) {
        WarehouseCommand command() {
            return new WarehouseCommand(code, name, branchId, address, status, Boolean.TRUE.equals(allowNegative), version);
        }
    }

    record LineRequest(@NotNull UUID variantId, @NotNull Integer quantity, BigDecimal unitCost, @Size(max = 500) String note) {
    }

    record DocumentRequest(@NotNull StockDocument.Type type, @NotNull UUID warehouseId, UUID targetWarehouseId,
            @Size(max = 500) String reason, @Size(max = 100) String requestId, @NotEmpty @Size(max = 500) List<@Valid LineRequest> lines) {
    }

    record ReorderRequest(@NotNull UUID warehouseId, @NotNull UUID variantId, @Min(0) Integer reorderPoint) {
    }

    record CountRequest(@NotNull UUID warehouseId, @Size(max = 500) String reason, List<UUID> variantIds) {
    }

    record CountLineRequest(@NotNull UUID variantId, @NotNull @Min(0) Integer counted, @Size(max = 500) String note) {
    }

    record CountLinesRequest(@NotEmpty List<@Valid CountLineRequest> lines) {
    }

    record ReserveRequest(@NotNull UUID warehouseId) {
    }

    record ShipLineRequest(@NotNull UUID orderItemId, @NotNull @Min(0) Integer quantity) {
    }

    /** warehouseId null = ship without stock (made-to-order). */
    record ShipRequest(UUID warehouseId, @Size(max = 100) String requestId, @Size(max = 100) String trackingCompany,
            @Size(max = 100) String trackingNumber, @Size(max = 500) @Pattern(regexp = "https?://.+") String trackingUrl, Boolean notifyCustomer,
            List<@Valid ShipLineRequest> lines) {
    }

    private final WarehouseService warehouses;
    private final InventoryService inventory;
    private final FulfillmentService fulfillment;

    InventoryController(WarehouseService warehouses, InventoryService inventory, FulfillmentService fulfillment) {
        this.warehouses = warehouses;
        this.inventory = inventory;
        this.fulfillment = fulfillment;
    }

    // ---------------------------------------------------------------- warehouses

    @GetMapping("/warehouses")
    List<WarehouseView> warehouses() {
        return warehouses.list();
    }

    @PostMapping("/warehouses")
    @ResponseStatus(HttpStatus.CREATED)
    WarehouseView createWarehouse(@Valid @RequestBody WarehouseRequest r) {
        return warehouses.create(r.command());
    }

    @GetMapping("/warehouses/{id}")
    WarehouseView warehouse(@PathVariable UUID id) {
        return warehouses.get(id);
    }

    @PutMapping("/warehouses/{id}")
    WarehouseView updateWarehouse(@PathVariable UUID id, @Valid @RequestBody WarehouseRequest r) {
        return warehouses.update(id, r.command());
    }

    @DeleteMapping("/warehouses/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteWarehouse(@PathVariable UUID id) {
        warehouses.delete(id);
    }

    // ---------------------------------------------------------------- balances & valuation

    @GetMapping("/inventory/balances")
    PageResponse<BalanceView> balances(@RequestParam(required = false) UUID warehouseId, @RequestParam(required = false) String q,
            @RequestParam(required = false) UUID variantId, @RequestParam(defaultValue = "false") boolean lowOnly,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return inventory.balances(warehouseId, q, variantId, lowOnly,
                PageQuery.of(page, size, sort, BALANCE_SORTS, Sort.by(Sort.Direction.DESC, "updatedAt")));
    }

    @GetMapping("/inventory/balances/export")
    ResponseEntity<byte[]> exportBalances(@RequestParam(required = false) UUID warehouseId,
            @RequestParam(defaultValue = "false") boolean lowOnly) {
        return Csv.download(inventory.exportBalances(warehouseId, lowOnly), "inventory-" + LocalDate.now() + ".csv");
    }

    @PutMapping("/inventory/reorder-points")
    BalanceView reorderPoint(@Valid @RequestBody ReorderRequest r) {
        return inventory.setReorderPoint(r.warehouseId(), r.variantId(), r.reorderPoint());
    }

    @GetMapping("/inventory/valuation")
    Valuation valuation() {
        return inventory.valuation();
    }

    @GetMapping("/inventory/movements")
    PageResponse<MovementView> movements(@RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID variantId, @RequestParam(required = false) StockMovement.Type type,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return inventory.movements(warehouseId, variantId, type, from, to,
                PageQuery.of(page, size, sort, MOVE_SORTS, Sort.by(Sort.Direction.DESC, "occurredAt")));
    }

    // ---------------------------------------------------------------- documents & counts

    @GetMapping("/inventory/documents")
    PageResponse<DocumentRow> documents(@RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) StockDocument.Type type, @RequestParam(required = false) StockDocument.Status status,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return inventory.documents(warehouseId, type, status,
                PageQuery.of(page, size, sort, DOC_SORTS, Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    @PostMapping("/inventory/documents")
    @ResponseStatus(HttpStatus.CREATED)
    DocumentDetail post(@Valid @RequestBody DocumentRequest r) {
        return inventory.post(new DocumentCommand(r.type(), r.warehouseId(), r.targetWarehouseId(), r.reason(), r.requestId(),
                r.lines().stream().map(l -> new LineInput(l.variantId(), l.quantity(), l.unitCost(), l.note())).toList()));
    }

    @GetMapping("/inventory/documents/{id}")
    DocumentDetail document(@PathVariable UUID id) {
        return inventory.document(id);
    }

    @PostMapping("/inventory/counts")
    @ResponseStatus(HttpStatus.CREATED)
    DocumentDetail openCount(@Valid @RequestBody CountRequest r) {
        return inventory.openCount(r.warehouseId(), r.reason(), r.variantIds());
    }

    @PutMapping("/inventory/counts/{id}/lines")
    DocumentDetail recordCount(@PathVariable UUID id, @Valid @RequestBody CountLinesRequest r) {
        return inventory.recordCount(id, r.lines().stream().map(l -> new CountLineInput(l.variantId(), l.counted(), l.note())).toList());
    }

    @PostMapping("/inventory/counts/{id}/post")
    DocumentDetail postCount(@PathVariable UUID id) {
        return inventory.postCount(id);
    }

    @PostMapping("/inventory/counts/{id}/cancel")
    DocumentDetail cancelCount(@PathVariable UUID id) {
        return inventory.cancelCount(id);
    }

    // ---------------------------------------------------------------- order fulfillment

    @GetMapping("/orders/{id}/fulfillment")
    OrderFulfillment fulfillment(@PathVariable UUID id) {
        return fulfillment.status(id);
    }

    @PostMapping("/orders/{id}/fulfillment/reserve")
    OrderFulfillment reserve(@PathVariable UUID id, @Valid @RequestBody ReserveRequest r) {
        return fulfillment.reserve(id, r.warehouseId());
    }

    @PostMapping("/orders/{id}/fulfillment/release")
    OrderFulfillment release(@PathVariable UUID id) {
        return fulfillment.release(id);
    }

    @PostMapping("/orders/{id}/fulfillment/{fulfillmentId}/retry-store")
    OrderFulfillment retryStore(@PathVariable UUID id, @PathVariable UUID fulfillmentId) {
        return fulfillment.retryStorePush(id, fulfillmentId);
    }

    @PostMapping("/orders/{id}/fulfillment/ship")
    OrderFulfillment ship(@PathVariable UUID id, @Valid @RequestBody ShipRequest r) {
        return fulfillment.ship(id, new ShipCommand(r.warehouseId(), r.requestId(), r.trackingCompany(), r.trackingNumber(), r.trackingUrl(),
                r.notifyCustomer() == null || r.notifyCustomer(), r.lines() == null ? null : r.lines().stream().map(l -> new ShipLine(l.orderItemId(), l.quantity())).toList()));
    }
}
