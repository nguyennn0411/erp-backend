package com.company.erp.modules.sales.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.sales.application.OrderService;
import com.company.erp.modules.sales.application.OrderService.OrderDetail;
import com.company.erp.modules.sales.application.OrderService.OrderRow;
import com.company.erp.shared.export.Csv;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/orders")
@Tag(name = "Orders")
class OrderController {

    private static final Map<String, String> SORTS = Map.of("placedAt", "placedAt", "totalPrice", "totalPrice", "name", "name");

    private final OrderService service;

    OrderController(OrderService service) {
        this.service = service;
    }

    private static OrderService.Filter filter(UUID storeId, UUID customerId, String financialStatus, String fulfillmentStatus,
            Instant from, Instant to, String q) {
        return new OrderService.Filter(storeId, customerId, financialStatus, fulfillmentStatus, from, to, q);
    }

    @GetMapping
    PageResponse<OrderRow> list(@RequestParam(required = false) UUID storeId, @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) String financialStatus, @RequestParam(required = false) String fulfillmentStatus,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        return service.list(filter(storeId, customerId, financialStatus, fulfillmentStatus, from, to, q),
                PageQuery.of(page, size, sort, SORTS, Sort.by(Sort.Direction.DESC, "placedAt")));
    }

    @GetMapping("/export")
    ResponseEntity<byte[]> export(@RequestParam(required = false) UUID storeId, @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) String financialStatus, @RequestParam(required = false) String fulfillmentStatus,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String q) {
        return Csv.download(service.exportCsv(filter(storeId, customerId, financialStatus, fulfillmentStatus, from, to, q)),
                "orders-" + LocalDate.now() + ".csv");
    }

    @GetMapping("/{id}")
    OrderDetail get(@PathVariable UUID id) {
        return service.get(id);
    }
}
