package com.company.erp.modules.workflow.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.workflow.application.MetricService;
import com.company.erp.modules.workflow.application.MetricService.Board;
import com.company.erp.modules.workflow.application.MetricService.LogCommand;
import com.company.erp.modules.workflow.domain.MetricStatus;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** KPI and SLA. {@code version} is null for a metric nobody has changed yet. Percentages are fractions (0.95). */
@RestController
@RequestMapping("/api/v1/workflow/metrics")
@Tag(name = "Operations workflow")
class WorkflowMetricController {

    record TargetRequest(@NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 4) BigDecimal target, Long version) {
    }

    record StatusRequest(@NotNull MetricStatus status, Long version) {
    }

    record LogRequest(@NotNull LocalDate week, @NotNull UUID userId, @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 4) BigDecimal value, @Min(1) int sample,
            @NotBlank @Size(max = 300) String sourceRef, @Size(max = 1000) String note, Long version) {
    }

    private final MetricService metrics;

    WorkflowMetricController(MetricService metrics) {
        this.metrics = metrics;
    }

    @GetMapping
    Board board() {
        return metrics.board();
    }

    @PutMapping("/{code}/target")
    Board target(@PathVariable String code, @Valid @RequestBody TargetRequest r) {
        return metrics.setTarget(code, r.target(), r.version());
    }

    @PutMapping("/{code}/status")
    Board status(@PathVariable String code, @Valid @RequestBody StatusRequest r) {
        return metrics.setStatus(code, r.status(), r.version());
    }

    @PutMapping("/{code}/log")
    Board log(@PathVariable String code, @Valid @RequestBody LogRequest r) {
        return metrics.log(code, new LogCommand(r.week(), r.userId(), r.value(), r.sample(), r.sourceRef(), r.note(), r.version()));
    }

    @DeleteMapping("/logs/{id}")
    Board deleteLog(@PathVariable UUID id) {
        return metrics.deleteLog(id);
    }
}
