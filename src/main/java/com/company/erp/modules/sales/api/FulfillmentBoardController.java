package com.company.erp.modules.sales.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.sales.application.OrderWorkService;
import com.company.erp.modules.sales.application.OrderWorkService.BoardFilter;
import com.company.erp.modules.sales.application.OrderWorkService.Card;
import com.company.erp.modules.sales.application.OrderWorkService.Counts;
import com.company.erp.modules.sales.application.OrderWorkService.UpdateCommand;
import com.company.erp.modules.sales.domain.OrderWork;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/fulfillment")
@Tag(name = "Fulfillment board")
class FulfillmentBoardController {

    private static final Map<String, String> SORTS = Map.of("dueAt", "dueAt", "stageChangedAt", "stageChangedAt", "createdAt", "createdAt");

    record UpdateRequest(OrderWork.Stage stage, UUID assigneeUserId, @Size(max = 2000) String internalNote, Long version) {
    }

    record BulkRequest(@NotEmpty @Size(max = 200) List<UUID> orderIds, OrderWork.Stage stage, UUID assigneeUserId, Boolean assign) {
    }

    private final OrderWorkService service;

    FulfillmentBoardController(OrderWorkService service) {
        this.service = service;
    }

    @GetMapping("/board")
    PageResponse<Card> board(@RequestParam(required = false) OrderWork.Stage stage, @RequestParam(required = false) UUID assigneeId,
            @RequestParam(defaultValue = "false") boolean unassigned, @RequestParam(defaultValue = "false") boolean overdue,
            @RequestParam(defaultValue = "false") boolean flagged, @RequestParam(required = false) UUID storeId,
            @RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        return service.board(new BoardFilter(stage, assigneeId, unassigned, overdue, flagged, storeId, q),
                PageQuery.of(page, size, sort, SORTS, Sort.by(Sort.Direction.ASC, "dueAt")));
    }

    @GetMapping("/counts")
    Counts counts() {
        return service.counts();
    }

    @GetMapping("/print")
    List<Card> print(@RequestParam List<UUID> orderIds) {
        return service.print(orderIds);
    }

    @PutMapping("/orders/{orderId}")
    Card update(@PathVariable UUID orderId, @Valid @RequestBody UpdateRequest r) {
        return service.update(orderId, new UpdateCommand(r.stage(), r.assigneeUserId(), r.internalNote(), r.version()));
    }

    @PostMapping("/orders/{orderId}/acknowledge")
    Card acknowledge(@PathVariable UUID orderId) {
        return service.acknowledge(orderId);
    }

    @PostMapping("/bulk")
    Map<String, Integer> bulk(@Valid @RequestBody BulkRequest r) {
        return Map.of("updated", service.bulk(r.orderIds(), r.stage(), r.assigneeUserId(), Boolean.TRUE.equals(r.assign())));
    }
}
