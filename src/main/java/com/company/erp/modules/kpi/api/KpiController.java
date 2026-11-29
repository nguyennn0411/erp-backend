package com.company.erp.modules.kpi.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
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

import com.company.erp.modules.kpi.application.KpiService;
import com.company.erp.modules.kpi.application.KpiService.CheckInView;
import com.company.erp.modules.kpi.application.KpiService.GoalView;
import com.company.erp.modules.kpi.application.KpiService.MyKpi;
import com.company.erp.modules.kpi.application.KpiService.ScoreRow;
import com.company.erp.modules.kpi.domain.KpiGoal;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "KPI")
class KpiController {

    private static final Map<String, String> SORTS = Map.of("period", "period", "title", "title", "weight", "weight",
            "createdAt", "createdAt");

    record GoalRequest(@NotNull UUID employeeId, @NotBlank String period, @NotBlank @Size(max = 300) String title,
            @Size(max = 2000) String description, @Size(max = 30) String unit,
            @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 15, fraction = 4) BigDecimal target,
            @NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("100") BigDecimal weight,
            KpiGoal.Direction direction, KpiGoal.Status status, Long version) {
        KpiService.GoalCommand toCommand() {
            return new KpiService.GoalCommand(employeeId, period, title, description, unit, target, weight, direction, status, version);
        }
    }

    record CheckInRequest(@NotNull @DecimalMin("0") @Digits(integer = 15, fraction = 4) BigDecimal value,
            @Size(max = 1000) String note) {
    }

    private final KpiService service;

    KpiController(KpiService service) {
        this.service = service;
    }

    @GetMapping("/kpi/goals")
    PageResponse<GoalView> list(@RequestParam(required = false) String period, @RequestParam(required = false) UUID employeeId,
            @RequestParam(required = false) UUID departmentId, @RequestParam(required = false) KpiGoal.Status status,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return service.list(period, employeeId, departmentId, status, PageQuery.of(page, size, sort, SORTS, Sort.by("createdAt")));
    }

    @PostMapping("/kpi/goals")
    @ResponseStatus(HttpStatus.CREATED)
    GoalView create(@Valid @RequestBody GoalRequest r) {
        return service.create(r.toCommand());
    }

    @PutMapping("/kpi/goals/{id}")
    GoalView update(@PathVariable UUID id, @Valid @RequestBody GoalRequest r) {
        return service.update(id, r.toCommand());
    }

    @DeleteMapping("/kpi/goals/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    @PostMapping("/kpi/goals/{id}/check-ins")
    GoalView checkIn(@PathVariable UUID id, @Valid @RequestBody CheckInRequest r) {
        return service.checkIn(id, r.value(), r.note());
    }

    @GetMapping("/kpi/goals/{id}/check-ins")
    List<CheckInView> history(@PathVariable UUID id) {
        return service.history(id);
    }

    @GetMapping("/kpi/scores")
    List<ScoreRow> scores(@RequestParam String period, @RequestParam(required = false) UUID departmentId) {
        return service.scores(period, departmentId);
    }

    @GetMapping("/me/kpi")
    MyKpi mine(@RequestParam String period) {
        return service.mine(period);
    }
}
