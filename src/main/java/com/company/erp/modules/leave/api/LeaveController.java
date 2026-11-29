package com.company.erp.modules.leave.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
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

import com.company.erp.modules.leave.application.LeaveService;
import com.company.erp.modules.leave.application.LeaveService.Balance;
import com.company.erp.modules.leave.application.LeaveService.LeaveTypeView;
import com.company.erp.modules.leave.application.LeaveService.RequestView;
import com.company.erp.modules.leave.domain.LeaveRequest;
import com.company.erp.modules.leave.domain.LeaveType;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Leave")
class LeaveController {

    private static final Map<String, String> SORTS = Map.of("startDate", "startDate", "createdAt", "createdAt", "status", "status");

    record LeaveTypeRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,50}") String code, @NotBlank @Size(max = 200) String name,
            Boolean paid, @DecimalMin("0") @DecimalMax("366") BigDecimal annualQuota, LeaveType.Status status, Long version) {
        LeaveService.LeaveTypeCommand toCommand() {
            return new LeaveService.LeaveTypeCommand(code, name, Boolean.TRUE.equals(paid), annualQuota, status, version);
        }
    }

    record CreateRequest(UUID employeeId, @NotNull UUID leaveTypeId, @NotNull LocalDate startDate, LocalDate endDate,
            Boolean halfDay, @Size(max = 1000) String reason) {
    }

    record DecisionRequest(@Size(max = 1000) String note) {
    }

    private final LeaveService service;

    LeaveController(LeaveService service) {
        this.service = service;
    }

    @GetMapping("/leave/types")
    List<LeaveTypeView> types() {
        return service.listTypes();
    }

    @PostMapping("/leave/types")
    @ResponseStatus(HttpStatus.CREATED)
    LeaveTypeView createType(@Valid @RequestBody LeaveTypeRequest r) {
        return service.saveType(null, r.toCommand());
    }

    @PutMapping("/leave/types/{id}")
    LeaveTypeView updateType(@PathVariable UUID id, @Valid @RequestBody LeaveTypeRequest r) {
        return service.saveType(id, r.toCommand());
    }

    @DeleteMapping("/leave/types/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteType(@PathVariable UUID id) {
        service.deleteType(id);
    }

    @GetMapping("/leave/requests")
    PageResponse<RequestView> list(@RequestParam(required = false) LeaveRequest.Status status,
            @RequestParam(required = false) UUID employeeId, @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return service.list(status, employeeId, departmentId, from, to,
                PageQuery.of(page, size, sort, SORTS, Sort.by(Sort.Direction.DESC, "startDate")));
    }

    @GetMapping("/leave/approvals")
    PageResponse<RequestView> approvals(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.approvals(PageQuery.of(page, size, null, SORTS, Sort.by("startDate")));
    }

    @PostMapping("/leave/requests")
    @ResponseStatus(HttpStatus.CREATED)
    RequestView create(@Valid @RequestBody CreateRequest r) {
        return service.create(new LeaveService.CreateCommand(r.employeeId(), r.leaveTypeId(), r.startDate(), r.endDate(),
                Boolean.TRUE.equals(r.halfDay()), r.reason()));
    }

    @PostMapping("/leave/requests/{id}/approve")
    RequestView approve(@PathVariable UUID id, @Valid @RequestBody(required = false) DecisionRequest r) {
        return service.decide(id, true, r == null ? null : r.note());
    }

    @PostMapping("/leave/requests/{id}/reject")
    RequestView reject(@PathVariable UUID id, @Valid @RequestBody DecisionRequest r) {
        return service.decide(id, false, r.note());
    }

    @PostMapping("/leave/requests/{id}/cancel")
    RequestView cancel(@PathVariable UUID id, @Valid @RequestBody(required = false) DecisionRequest r) {
        return service.cancel(id, r == null ? null : r.note());
    }

    @GetMapping("/leave/balances")
    List<Balance> balances(@RequestParam UUID employeeId, @RequestParam int year) {
        return service.balances(employeeId, year);
    }

    @GetMapping("/me/leave/requests")
    PageResponse<RequestView> mine(@RequestParam(required = false) LeaveRequest.Status status,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.mine(status, PageQuery.of(page, size, null, SORTS, Sort.by(Sort.Direction.DESC, "startDate")));
    }

    @GetMapping("/me/leave/balances")
    List<Balance> myBalances(@RequestParam int year) {
        return service.balances(null, year);
    }
}
