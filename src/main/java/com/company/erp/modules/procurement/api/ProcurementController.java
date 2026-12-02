package com.company.erp.modules.procurement.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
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

import com.company.erp.modules.procurement.application.PurchasingService;
import com.company.erp.modules.procurement.application.PurchasingService.Dashboard;
import com.company.erp.modules.procurement.application.PurchasingService.OrderDetail;
import com.company.erp.modules.procurement.application.PurchasingService.OrderInput;
import com.company.erp.modules.procurement.application.PurchasingService.OrderLineInput;
import com.company.erp.modules.procurement.application.PurchasingService.OrderRow;
import com.company.erp.modules.procurement.application.PurchasingService.PaymentCommand;
import com.company.erp.modules.procurement.application.PurchasingService.ReceiveCommand;
import com.company.erp.modules.procurement.application.PurchasingService.ReceiveLine;
import com.company.erp.modules.procurement.application.PurchasingService.RequestDetail;
import com.company.erp.modules.procurement.application.PurchasingService.RequestInput;
import com.company.erp.modules.procurement.application.PurchasingService.RequestLineInput;
import com.company.erp.modules.procurement.application.PurchasingService.RequestRow;
import com.company.erp.modules.procurement.application.SupplierService;
import com.company.erp.modules.procurement.application.SupplierService.OfferInput;
import com.company.erp.modules.procurement.application.SupplierService.OfferView;
import com.company.erp.modules.procurement.application.SupplierService.SupplierDetail;
import com.company.erp.modules.procurement.application.SupplierService.SupplierRow;
import com.company.erp.modules.procurement.domain.PurchaseOrder;
import com.company.erp.modules.procurement.domain.PurchasePayment;
import com.company.erp.modules.procurement.domain.PurchaseRequest;
import com.company.erp.modules.procurement.domain.Supplier;
import com.company.erp.shared.export.Csv;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Procurement")
class ProcurementController {

    private static final Map<String, String> SUPPLIER_SORTS = Map.of("name", "name", "code", "code", "createdAt", "createdAt");
    private static final Map<String, String> DOC_SORTS = Map.of("createdAt", "createdAt", "number", "number");

    record SupplierRequest(@NotBlank @Size(max = 30) @Pattern(regexp = "[A-Za-z0-9_-]+") String code,
            @NotBlank @Size(max = 255) String name, @Size(max = 50) String taxCode, @Email @Size(max = 320) String email,
            @Size(max = 50) String phone, @Size(max = 500) String address, @Size(max = 200) String contactName,
            @Min(0) @Max(365) Integer paymentTermsDays, @NotBlank @Pattern(regexp = "[A-Za-z]{3}") String currency, Supplier.Status status,
            @Size(max = 2000) String notes, Long version) {
        Supplier.Profile profile() {
            return new Supplier.Profile(code, name, taxCode, email, phone, address, contactName,
                    paymentTermsDays == null ? 0 : paymentTermsDays, currency, status, notes);
        }
    }

    record OfferRequest(@NotNull UUID variantId, @Size(max = 100) String supplierSku, @NotNull @Min(0) BigDecimal unitPrice,
            @Pattern(regexp = "[A-Za-z]{3}") String currency, @Min(0) @Max(365) Integer leadTimeDays, @Min(1) Integer minOrderQty,
            Long version) {
    }

    record ReviewRequest(UUID purchaseOrderId, @NotNull @Min(1) @Max(5) Integer qualityRating,
            @NotNull @Min(1) @Max(5) Integer deliveryRating,
            @Size(max = 2000) String comment) {
    }

    record RequestLineRequest(@NotNull UUID variantId, @NotNull @Min(1) Integer quantity, @Min(0) BigDecimal estimatedUnitPrice, UUID supplierId,
            @Size(max = 500) String note) {
    }

    record PurchaseRequestRequest(UUID departmentId, @NotNull UUID warehouseId, LocalDate neededBy, @Size(max = 1000) String reason,
            @NotEmpty @Size(max = 200) List<@Valid RequestLineRequest> lines, Long version) {
        RequestInput input() {
            return new RequestInput(departmentId, warehouseId, neededBy, reason, lines.stream()
                    .map(l -> new RequestLineInput(l.variantId(), l.quantity(), l.estimatedUnitPrice(), l.supplierId(), l.note())).toList());
        }
    }

    record DecisionRequest(@Size(max = 1000) String note) {
    }

    record OrderFromRequest(@NotNull UUID supplierId) {
    }

    record OrderLineRequest(@NotNull UUID variantId, @NotNull @Min(1) Integer quantity, @NotNull @Min(0) BigDecimal unitPrice) {
    }

    record PurchaseOrderRequest(@NotNull UUID supplierId, @NotNull UUID warehouseId, @Pattern(regexp = "[A-Za-z]{3}") String currency,
            LocalDate expectedDate, @Size(max = 2000) String notes, @NotEmpty @Size(max = 200) List<@Valid OrderLineRequest> lines,
            Long version) {
        OrderInput input() {
            return new OrderInput(supplierId, warehouseId, currency, expectedDate, notes,
                    lines.stream().map(l -> new OrderLineInput(l.variantId(), l.quantity(), l.unitPrice())).toList());
        }
    }

    record CancelRequest(@Size(max = 500) String reason) {
    }

    record ReceiveLineRequest(@NotNull UUID lineId, @NotNull @Min(0) Integer quantity) {
    }

    record ReceiveRequest(@NotBlank @Size(max = 50) String requestId, BigDecimal exchangeRate, List<@Valid ReceiveLineRequest> lines) {
    }

    record PaymentRequest(@NotNull BigDecimal amount, LocalDate paidOn, PurchasePayment.Method method, @Size(max = 100) String reference,
            @Size(max = 500) String note) {
    }

    private final SupplierService suppliers;
    private final PurchasingService purchasing;

    ProcurementController(SupplierService suppliers, PurchasingService purchasing) {
        this.suppliers = suppliers;
        this.purchasing = purchasing;
    }

    // ---------------------------------------------------------------- suppliers

    @GetMapping("/suppliers")
    PageResponse<SupplierRow> suppliers(@RequestParam(required = false) String q, @RequestParam(required = false) Supplier.Status status,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return suppliers.list(q, status, PageQuery.of(page, size, sort, SUPPLIER_SORTS, Sort.by("name")));
    }

    @PostMapping("/suppliers")
    @ResponseStatus(HttpStatus.CREATED)
    SupplierDetail createSupplier(@Valid @RequestBody SupplierRequest r) {
        return suppliers.create(r.profile());
    }

    @GetMapping("/suppliers/{id}")
    SupplierDetail supplier(@PathVariable UUID id) {
        return suppliers.get(id);
    }

    @PutMapping("/suppliers/{id}")
    SupplierDetail updateSupplier(@PathVariable UUID id, @Valid @RequestBody SupplierRequest r) {
        return suppliers.update(id, r.profile(), r.version());
    }

    @DeleteMapping("/suppliers/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteSupplier(@PathVariable UUID id) {
        suppliers.delete(id);
    }

    @PutMapping("/suppliers/{id}/products")
    SupplierDetail upsertOffer(@PathVariable UUID id, @Valid @RequestBody OfferRequest r) {
        return suppliers.upsertOffer(id, new OfferInput(r.variantId(), r.supplierSku(), r.unitPrice(), r.currency(), r.leadTimeDays(),
                r.minOrderQty() == null ? 1 : r.minOrderQty()), r.version());
    }

    @DeleteMapping("/suppliers/{id}/products/{variantId}")
    SupplierDetail removeOffer(@PathVariable UUID id, @PathVariable UUID variantId) {
        return suppliers.removeOffer(id, variantId);
    }

    @PostMapping("/suppliers/{id}/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    SupplierDetail review(@PathVariable UUID id, @Valid @RequestBody ReviewRequest r) {
        return suppliers.review(id, r.purchaseOrderId(), r.qualityRating(), r.deliveryRating(), r.comment());
    }

    @GetMapping("/supplier-offers")
    List<OfferView> offers(@RequestParam UUID variantId) {
        return suppliers.offersForVariant(variantId);
    }

    // ---------------------------------------------------------------- purchase requests

    @GetMapping("/purchase-requests")
    PageResponse<RequestRow> requests(@RequestParam(required = false) PurchaseRequest.Status status,
            @RequestParam(required = false) String q, @RequestParam(defaultValue = "false") boolean mine,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return purchasing.requests(status, q, mine, PageQuery.of(page, size, sort, DOC_SORTS, Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    @PostMapping("/purchase-requests")
    @ResponseStatus(HttpStatus.CREATED)
    RequestDetail createRequest(@Valid @RequestBody PurchaseRequestRequest r) {
        return purchasing.createRequest(r.input());
    }

    @GetMapping("/purchase-requests/{id}")
    RequestDetail request(@PathVariable UUID id) {
        return purchasing.request(id);
    }

    @PutMapping("/purchase-requests/{id}")
    RequestDetail updateRequest(@PathVariable UUID id, @Valid @RequestBody PurchaseRequestRequest r) {
        return purchasing.updateRequest(id, r.input(), r.version());
    }

    @PostMapping("/purchase-requests/{id}/submit")
    RequestDetail submit(@PathVariable UUID id) {
        return purchasing.submitRequest(id);
    }

    @PostMapping("/purchase-requests/{id}/approve")
    RequestDetail approve(@PathVariable UUID id, @Valid @RequestBody(required = false) DecisionRequest r) {
        return purchasing.decideRequest(id, true, r == null ? null : r.note());
    }

    @PostMapping("/purchase-requests/{id}/reject")
    RequestDetail reject(@PathVariable UUID id, @Valid @RequestBody DecisionRequest r) {
        return purchasing.decideRequest(id, false, r.note());
    }

    @PostMapping("/purchase-requests/{id}/cancel")
    RequestDetail cancelRequest(@PathVariable UUID id) {
        return purchasing.cancelRequest(id);
    }

    @PostMapping("/purchase-requests/{id}/order")
    @ResponseStatus(HttpStatus.CREATED)
    OrderDetail orderFromRequest(@PathVariable UUID id, @Valid @RequestBody OrderFromRequest r) {
        return purchasing.orderFromRequest(id, r.supplierId());
    }

    // ---------------------------------------------------------------- purchase orders

    @GetMapping("/purchase-orders")
    PageResponse<OrderRow> orders(@RequestParam(required = false) UUID supplierId, @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) PurchaseOrder.Status status,
            @RequestParam(required = false) PurchaseOrder.PaymentStatus paymentStatus, @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return purchasing.orders(supplierId, warehouseId, status, paymentStatus, q,
                PageQuery.of(page, size, sort, DOC_SORTS, Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    @GetMapping("/purchase-orders/export")
    ResponseEntity<byte[]> exportOrders(@RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) PurchaseOrder.Status status) {
        return Csv.download(purchasing.exportOrders(supplierId, status), "purchase-orders-" + LocalDate.now() + ".csv");
    }

    @PostMapping("/purchase-orders")
    @ResponseStatus(HttpStatus.CREATED)
    OrderDetail createOrder(@Valid @RequestBody PurchaseOrderRequest r) {
        return purchasing.createOrder(r.input());
    }

    @GetMapping("/purchase-orders/{id}")
    OrderDetail order(@PathVariable UUID id) {
        return purchasing.order(id);
    }

    @PutMapping("/purchase-orders/{id}")
    OrderDetail updateOrder(@PathVariable UUID id, @Valid @RequestBody PurchaseOrderRequest r) {
        return purchasing.updateOrder(id, r.input(), r.version());
    }

    @PostMapping("/purchase-orders/{id}/place")
    OrderDetail place(@PathVariable UUID id) {
        return purchasing.placeOrder(id);
    }

    @PostMapping("/purchase-orders/{id}/cancel")
    OrderDetail cancelOrder(@PathVariable UUID id, @Valid @RequestBody(required = false) CancelRequest r) {
        return purchasing.cancelOrder(id, r == null ? null : r.reason());
    }

    @PostMapping("/purchase-orders/{id}/receipts")
    OrderDetail receive(@PathVariable UUID id, @Valid @RequestBody ReceiveRequest r) {
        return purchasing.receive(id, new ReceiveCommand(r.requestId(), r.exchangeRate(),
                r.lines() == null ? null : r.lines().stream().map(l -> new ReceiveLine(l.lineId(), l.quantity())).toList()));
    }

    @PostMapping("/purchase-orders/{id}/payments")
    OrderDetail pay(@PathVariable UUID id, @Valid @RequestBody PaymentRequest r) {
        return purchasing.recordPayment(id, new PaymentCommand(r.amount(), r.paidOn(), r.method(), r.reference(), r.note()));
    }

    @GetMapping("/procurement/dashboard")
    Dashboard dashboard() {
        return purchasing.dashboard();
    }
}
