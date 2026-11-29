package com.company.erp.modules.payroll.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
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

import com.company.erp.modules.payroll.application.PayrollService;
import com.company.erp.modules.payroll.application.PayrollService.CompensationRow;
import com.company.erp.modules.payroll.application.PayrollService.Payslip;
import com.company.erp.modules.payroll.application.PayrollService.PolicyView;
import com.company.erp.modules.payroll.application.PayrollService.RunDetail;
import com.company.erp.modules.payroll.application.PayrollService.RunView;
import com.company.erp.modules.payroll.domain.PayrollCalculator;
import com.company.erp.modules.payroll.domain.PayrollRun;
import com.company.erp.shared.export.Csv;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Payroll")
class PayrollController {

    private static final Map<String, String> SORTS = Map.of("periodStart", "periodStart", "createdAt", "createdAt", "status", "status");

    record CompensationRequest(@NotNull @DecimalMin("0") @Digits(integer = 17, fraction = 2) BigDecimal baseSalary,
            @DecimalMin("0") @Digits(integer = 17, fraction = 2) BigDecimal allowance,
            @DecimalMin("0") @Digits(integer = 17, fraction = 2) BigDecimal nonTaxableAllowance,
            @DecimalMin("0") @Digits(integer = 17, fraction = 2) BigDecimal insuranceSalary,
            @Min(0) @Max(20) Integer dependents, LocalDate effectiveFrom, Long version) {
    }

    record CreateRunRequest(@NotBlank @Size(max = 200) String name, @NotNull LocalDate periodStart, @NotNull LocalDate periodEnd,
            PayrollRun.PaidDaysSource paidDaysSource) {
    }

    record VersionRequest(@NotNull Long version) {
    }

    record RejectRequest(@NotBlank @Size(max = 1000) String note, @NotNull Long version) {
    }

    record LineRequest(@DecimalMin("0") @DecimalMax("31") @Digits(integer = 3, fraction = 1) BigDecimal paidDays,
            @DecimalMin("0") @Digits(integer = 17, fraction = 2) BigDecimal bonus,
            @DecimalMin("0") @Digits(integer = 17, fraction = 2) BigDecimal otherDeduction,
            @Size(max = 500) String note, @NotNull Long version) {
    }

    record BracketRequest(@DecimalMin("0") BigDecimal upTo, @NotNull @DecimalMin("0") @DecimalMax("0.99") BigDecimal rate) {
    }

    record PolicyRequest(@NotNull @DecimalMin("0") @DecimalMax("0.5") BigDecimal employeeInsuranceRate,
            @DecimalMin("0") BigDecimal insuranceSalaryCap, @NotNull @DecimalMin("0") BigDecimal personalDeduction,
            @NotNull @DecimalMin("0") BigDecimal dependentDeduction, @NotEmpty List<@Valid BracketRequest> taxBrackets,
            Long version) {
    }

    private final PayrollService service;

    PayrollController(PayrollService service) {
        this.service = service;
    }

    @GetMapping("/payroll/policy")
    PolicyView policy() {
        return service.policy();
    }

    @PutMapping("/payroll/policy")
    PolicyView updatePolicy(@Valid @RequestBody PolicyRequest r) {
        return service.updatePolicy(r.employeeInsuranceRate(), r.insuranceSalaryCap(), r.personalDeduction(),
                r.dependentDeduction(), r.taxBrackets().stream().map(b -> new PayrollCalculator.Bracket(b.upTo(), b.rate())).toList(),
                r.version());
    }

    @GetMapping("/payroll/compensations")
    List<CompensationRow> compensations(@RequestParam(required = false) String q,
            @RequestParam(defaultValue = "false") boolean includeTerminated) {
        return service.compensations(q, includeTerminated);
    }

    @PutMapping("/payroll/compensations/{employeeId}")
    CompensationRow saveCompensation(@PathVariable UUID employeeId, @Valid @RequestBody CompensationRequest r) {
        return service.saveCompensation(employeeId, new PayrollService.CompensationCommand(r.baseSalary(), r.allowance(),
                r.nonTaxableAllowance(), r.insuranceSalary(), r.dependents() == null ? 0 : r.dependents(), r.effectiveFrom(), r.version()));
    }

    @GetMapping("/payroll/runs")
    PageResponse<RunView> runs(@RequestParam(required = false) PayrollRun.Status status,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return service.list(status, PageQuery.of(page, size, sort, SORTS, Sort.by(Sort.Direction.DESC, "periodStart")));
    }

    @PostMapping("/payroll/runs")
    @ResponseStatus(HttpStatus.CREATED)
    RunDetail create(@Valid @RequestBody CreateRunRequest r) {
        return service.create(r.name(), r.periodStart(), r.periodEnd(), r.paidDaysSource());
    }

    @GetMapping("/payroll/runs/{id}")
    RunDetail get(@PathVariable UUID id) {
        return service.get(id);
    }

    @DeleteMapping("/payroll/runs/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    @PostMapping("/payroll/runs/{id}/recalculate")
    RunDetail recalculate(@PathVariable UUID id, @Valid @RequestBody VersionRequest r) {
        return service.recalculate(id, r.version());
    }

    @PutMapping("/payroll/runs/{id}/lines/{lineId}")
    RunDetail updateLine(@PathVariable UUID id, @PathVariable UUID lineId, @Valid @RequestBody LineRequest r) {
        return service.updateLine(id, lineId, r.paidDays(), r.bonus(), r.otherDeduction(), r.note(), r.version());
    }

    @PostMapping("/payroll/runs/{id}/submit")
    RunDetail submit(@PathVariable UUID id, @Valid @RequestBody VersionRequest r) {
        return service.submit(id, r.version());
    }

    @PostMapping("/payroll/runs/{id}/approve")
    RunDetail approve(@PathVariable UUID id, @Valid @RequestBody VersionRequest r) {
        return service.approve(id, r.version());
    }

    @PostMapping("/payroll/runs/{id}/reject")
    RunDetail reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest r) {
        return service.reject(id, r.note(), r.version());
    }

    @PostMapping("/payroll/runs/{id}/mark-paid")
    RunDetail markPaid(@PathVariable UUID id, @Valid @RequestBody VersionRequest r) {
        return service.markPaid(id, r.version());
    }

    @GetMapping("/payroll/runs/{id}/export")
    ResponseEntity<byte[]> export(@PathVariable UUID id) {
        return Csv.download(service.exportCsv(id), "payroll-" + id + ".csv");
    }

    @GetMapping("/me/payslips")
    List<Payslip> myPayslips() {
        return service.myPayslips();
    }
}
