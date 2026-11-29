package com.company.erp.modules.payroll.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.access.MemberDirectory;
import com.company.erp.modules.attendance.WorkCalendar;
import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.employees.EmployeeAccess;
import com.company.erp.modules.employees.EmployeeDirectory;
import com.company.erp.modules.employees.EmployeeDirectory.EmployeeRef;
import com.company.erp.modules.leave.LeaveDirectory;
import com.company.erp.modules.payroll.domain.Compensation;
import com.company.erp.modules.payroll.domain.PayrollCalculator;
import com.company.erp.modules.payroll.domain.PayrollLine;
import com.company.erp.modules.payroll.domain.PayrollPolicy;
import com.company.erp.modules.payroll.domain.PayrollRun;
import com.company.erp.modules.payroll.repository.CompensationRepository;
import com.company.erp.modules.payroll.repository.PayrollLineRepository;
import com.company.erp.modules.payroll.repository.PayrollPolicyRepository;
import com.company.erp.modules.payroll.repository.PayrollRunRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.export.Csv;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Payroll runs, compensation and policy. Authorization uses only company-wide {@code payroll:*} permissions,
 * independent from HR permissions. Separation of duties: the user who submitted a run cannot approve it.
 * Salary amounts are never written to the audit log.
 */
@Service
public class PayrollService implements com.company.erp.modules.payroll.PayrollStatistics {

    public record PolicyView(BigDecimal employeeInsuranceRate, BigDecimal insuranceSalaryCap, BigDecimal personalDeduction,
            BigDecimal dependentDeduction, List<PayrollCalculator.Bracket> taxBrackets, long version) {
    }

    public record CompensationView(BigDecimal baseSalary, BigDecimal allowance, BigDecimal nonTaxableAllowance,
            BigDecimal insuranceSalary, int dependents, LocalDate effectiveFrom, long version) {
        static CompensationView of(Compensation c) {
            return c == null ? null : new CompensationView(c.getBaseSalary(), c.getAllowance(), c.getNonTaxableAllowance(),
                    c.getInsuranceSalary(), c.getDependents(), c.getEffectiveFrom(), c.getVersion() == null ? 0 : c.getVersion());
        }
    }

    public record CompensationRow(UUID employeeId, String employeeCode, String employeeName, String employeeStatus,
            CompensationView compensation) {
    }

    public record CompensationCommand(BigDecimal baseSalary, BigDecimal allowance, BigDecimal nonTaxableAllowance,
            BigDecimal insuranceSalary, int dependents, LocalDate effectiveFrom, Long version) {
    }

    public record RunView(UUID id, String name, LocalDate periodStart, LocalDate periodEnd, String status, String paidDaysSource,
            String currency, BigDecimal standardDays, BigDecimal totalGross, BigDecimal totalInsurance, BigDecimal totalTax,
            BigDecimal totalNet, int employeeCount, UUID createdBy, UUID submittedBy, String submittedByName,
            Instant submittedAt, UUID approvedBy, String approvedByName, Instant approvedAt, Instant paidAt,
            String rejectionNote, long version, Instant createdAt) {
    }

    public record LineView(UUID id, UUID employeeId, String employeeCode, String employeeName, BigDecimal baseSalary,
            BigDecimal allowance, BigDecimal nonTaxableAllowance, BigDecimal standardDays, BigDecimal paidDays,
            BigDecimal earnedBase, BigDecimal bonus, BigDecimal otherDeduction, BigDecimal gross, BigDecimal insuranceBase,
            BigDecimal insurance, int dependents, BigDecimal taxableIncome, BigDecimal incomeTax, BigDecimal net, String note,
            long version) {
        static LineView of(PayrollLine l) {
            return new LineView(l.getId(), l.getEmployeeId(), l.getEmployeeCode(), l.getEmployeeName(), l.getBaseSalary(),
                    l.getAllowance(), l.getNonTaxableAllowance(), l.getStandardDays(), l.getPaidDays(), l.getEarnedBase(),
                    l.getBonus(), l.getOtherDeduction(), l.getGross(), l.getInsuranceBase(), l.getInsurance(), l.getDependents(),
                    l.getTaxableIncome(), l.getIncomeTax(), l.getNet(), l.getNote(), l.getVersion() == null ? 0 : l.getVersion());
        }
    }

    public record MissingCompensation(UUID employeeId, String employeeCode, String employeeName) {
    }

    public record RunDetail(RunView run, List<LineView> lines, List<MissingCompensation> missingCompensation) {
    }

    public record Payslip(UUID runId, String runName, LocalDate periodStart, LocalDate periodEnd, String runStatus,
            String currency, LineView line) {
    }

    private final PayrollRunRepository runs;
    private final PayrollLineRepository lines;
    private final CompensationRepository compensations;
    private final PayrollPolicyRepository policies;
    private final EmployeeDirectory employees;
    private final EmployeeAccess employeeAccess;
    private final WorkCalendar calendar;
    private final LeaveDirectory leave;
    private final CompanyDirectory companies;
    private final MemberDirectory members;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final JsonMapper json;
    private final Clock clock;

    public PayrollService(PayrollRunRepository runs, PayrollLineRepository lines, CompensationRepository compensations,
            PayrollPolicyRepository policies, EmployeeDirectory employees, EmployeeAccess employeeAccess, WorkCalendar calendar,
            LeaveDirectory leave, CompanyDirectory companies, MemberDirectory members, AccessControl access,
            AuditPublisher audit, JsonMapper json, Clock clock) {
        this.runs = runs;
        this.lines = lines;
        this.compensations = compensations;
        this.policies = policies;
        this.employees = employees;
        this.employeeAccess = employeeAccess;
        this.calendar = calendar;
        this.leave = leave;
        this.companies = companies;
        this.members = members;
        this.access = access;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- policy

    @Transactional(readOnly = true)
    public PolicyView policy() {
        access.require("payroll:read");
        return policyView(loadPolicy(access.requireCompanyId()));
    }

    @Transactional
    public PolicyView updatePolicy(BigDecimal rate, BigDecimal cap, BigDecimal personal, BigDecimal dependent,
            List<PayrollCalculator.Bracket> brackets, Long version) {
        access.require("payroll:manage");
        UUID companyId = access.requireCompanyId();
        try {
            PayrollCalculator.validate(brackets);
        } catch (IllegalArgumentException e) {
            throw ErpException.badRequest("INVALID_TAX_BRACKETS", e.getMessage());
        }
        PayrollPolicy p = policies.findByCompanyId(companyId).orElse(null);
        if (p == null) {
            p = new PayrollPolicy(companyId);
        } else if (version == null || version.longValue() != p.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The policy was modified by someone else. Reload and try again.");
        }
        p.update(rate, cap, personal, dependent, json.writeValueAsString(brackets));
        policies.saveAndFlush(p);
        audit.record("payroll.policy_updated", "payroll_policy", p.getId(), "Updated payroll policy", Map.of());
        return policyView(p);
    }

    // ---------------------------------------------------------------- compensation

    @Transactional(readOnly = true)
    public List<CompensationRow> compensations(String q, boolean includeTerminated) {
        access.require("payroll:read");
        UUID companyId = access.requireCompanyId();
        String query = q == null ? null : q.trim().toLowerCase();
        List<EmployeeRef> list = employees.list(companyId, null).stream()
                .filter(e -> includeTerminated || !e.terminated())
                .filter(e -> query == null || query.isEmpty() || e.code().toLowerCase().contains(query)
                        || e.fullName().toLowerCase().contains(query))
                .toList();
        Map<UUID, Compensation> idx = compensations.findByCompanyIdAndEmployeeIdIn(companyId,
                list.stream().map(EmployeeRef::id).toList()).stream().collect(Collectors.toMap(Compensation::getEmployeeId, c -> c));
        return list.stream().map(e -> new CompensationRow(e.id(), e.code(), e.fullName(), e.status(),
                CompensationView.of(idx.get(e.id())))).toList();
    }

    @Transactional
    public CompensationRow saveCompensation(UUID employeeId, CompensationCommand cmd) {
        access.require("payroll:update");
        UUID companyId = access.requireCompanyId();
        EmployeeRef e = employeeAccess.load(employeeId);
        Compensation c = compensations.findByCompanyIdAndEmployeeId(companyId, e.id()).orElse(null);
        boolean created = c == null;
        if (created) {
            c = new Compensation(companyId, e.id());
        } else if (cmd.version() == null || cmd.version().longValue() != c.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The compensation was modified by someone else. Reload and try again.");
        }
        c.update(cmd.baseSalary(), zero(cmd.allowance()), zero(cmd.nonTaxableAllowance()), cmd.insuranceSalary(), cmd.dependents(),
                cmd.effectiveFrom() == null ? LocalDate.now(clock) : cmd.effectiveFrom());
        compensations.saveAndFlush(c);
        audit.record(created ? "payroll.compensation_created" : "payroll.compensation_updated", "employee", e.id(),
                "Updated compensation of " + e.fullName(), Map.of());
        return new CompensationRow(e.id(), e.code(), e.fullName(), e.status(), CompensationView.of(c));
    }

    // ---------------------------------------------------------------- runs

    @Transactional(readOnly = true)
    public PageResponse<RunView> list(PayrollRun.Status status, Pageable pageable) {
        access.require("payroll:read");
        UUID companyId = access.requireCompanyId();
        var page = runs.search(companyId, status, pageable);
        Map<UUID, String> names = userNames(companyId, page.getContent());
        return PageResponse.of(page, r -> runView(r, names));
    }

    @Transactional(readOnly = true)
    public RunDetail get(UUID id) {
        access.require("payroll:read");
        return detail(load(id));
    }

    @Transactional
    public RunDetail create(String name, LocalDate start, LocalDate end, PayrollRun.PaidDaysSource source) {
        access.require("payroll:create");
        UUID companyId = access.requireCompanyId();
        if (end.isBefore(start) || start.plusDays(31).isBefore(end)) {
            throw ErpException.badRequest("INVALID_PERIOD", "A payroll period must be between 1 and 32 days");
        }
        if (runs.existsByCompanyIdAndPeriodStartAndPeriodEnd(companyId, start, end)) {
            throw ErpException.conflict("PAYROLL_PERIOD_EXISTS", "A payroll run already exists for this period");
        }
        String currency = companies.findById(companyId).map(CompanyDirectory.CompanySummary::baseCurrency).orElse("VND");
        PayrollRun run = new PayrollRun(companyId, name, start, end, source == null ? PayrollRun.PaidDaysSource.FULL : source,
                currency, BigDecimal.valueOf(calendar.workingDays(companyId, start, end)), CurrentUser.id());
        runs.saveAndFlush(run);
        generateLines(run, Map.of());
        audit.record("payroll.run_created", "payroll_run", run.getId(), "Created payroll run " + run.getName(),
                Map.of("periodStart", start.toString(), "periodEnd", end.toString(), "employees", run.getEmployeeCount()));
        return detail(run);
    }

    /** Regenerates lines from current compensation, attendance and leave; keeps manual bonus/deduction/note. */
    @Transactional
    public RunDetail recalculate(UUID id, Long version) {
        access.require("payroll:update");
        PayrollRun run = load(id);
        checkVersion(run, version);
        run.requireDraft();
        Map<UUID, PayrollLine> previous = lines.findByCompanyIdAndRunIdOrderByEmployeeCodeAsc(run.getCompanyId(), run.getId())
                .stream().collect(Collectors.toMap(PayrollLine::getEmployeeId, Function.identity()));
        lines.deleteRunLines(run.getCompanyId(), run.getId());
        run = load(id);
        run.setStandardDays(BigDecimal.valueOf(calendar.workingDays(run.getCompanyId(), run.getPeriodStart(), run.getPeriodEnd())));
        generateLines(run, previous);
        audit.record("payroll.run_recalculated", "payroll_run", run.getId(), "Recalculated payroll run " + run.getName(),
                Map.of("employees", run.getEmployeeCount()));
        return detail(run);
    }

    @Transactional
    public RunDetail updateLine(UUID runId, UUID lineId, BigDecimal paidDays, BigDecimal bonus, BigDecimal otherDeduction,
            String note, Long version) {
        access.require("payroll:update");
        PayrollRun run = load(runId);
        run.requireDraft();
        PayrollLine line = lines.findByIdAndCompanyIdAndRunId(lineId, run.getCompanyId(), run.getId())
                .orElseThrow(() -> ErpException.notFound("payroll_line"));
        if (version == null || version.longValue() != line.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The line was modified by someone else. Reload and try again.");
        }
        if (paidDays != null && paidDays.compareTo(line.getStandardDays()) > 0) {
            throw ErpException.badRequest("PAID_DAYS_EXCEED_STANDARD", "Paid days cannot exceed the standard working days");
        }
        line.adjust(paidDays, bonus, otherDeduction, note);
        line.recalculate(calculatorPolicy(loadPolicy(run.getCompanyId())), scale(run.getCurrency()));
        lines.saveAndFlush(line);
        refreshTotals(run);
        audit.record("payroll.line_adjusted", "payroll_run", run.getId(), "Adjusted payslip of " + line.getEmployeeName(),
                Map.of("employeeId", line.getEmployeeId().toString()));
        return detail(run);
    }

    @Transactional
    public RunDetail submit(UUID id, Long version) {
        access.require("payroll:update");
        PayrollRun run = load(id);
        checkVersion(run, version);
        if (run.getEmployeeCount() == 0) {
            throw ErpException.unprocessable("PAYROLL_EMPTY", "The payroll run has no payslips");
        }
        run.submit(CurrentUser.id(), clock.instant());
        runs.saveAndFlush(run);
        audit.record("payroll.run_submitted", "payroll_run", run.getId(), "Submitted payroll run " + run.getName(), Map.of());
        return detail(run);
    }

    @Transactional
    public RunDetail approve(UUID id, Long version) {
        access.require("payroll:approve");
        PayrollRun run = load(id);
        checkVersion(run, version);
        if (CurrentUser.id().equals(run.getSubmittedBy())) {
            throw ErpException.unprocessable("SELF_APPROVAL_NOT_ALLOWED", "The submitter of a payroll run cannot approve it");
        }
        run.approve(CurrentUser.id(), clock.instant());
        runs.saveAndFlush(run);
        audit.record("payroll.run_approved", "payroll_run", run.getId(), "Approved payroll run " + run.getName(), Map.of());
        return detail(run);
    }

    @Transactional
    public RunDetail reject(UUID id, String note, Long version) {
        access.require("payroll:approve");
        if (note == null || note.isBlank()) throw ErpException.badRequest("REASON_REQUIRED", "A reason is required to reject");
        PayrollRun run = load(id);
        checkVersion(run, version);
        run.reject(note);
        runs.saveAndFlush(run);
        audit.record("payroll.run_rejected", "payroll_run", run.getId(), "Rejected payroll run " + run.getName(), Map.of());
        return detail(run);
    }

    @Transactional
    public RunDetail markPaid(UUID id, Long version) {
        access.require("payroll:approve");
        PayrollRun run = load(id);
        checkVersion(run, version);
        run.markPaid(clock.instant());
        runs.saveAndFlush(run);
        audit.record("payroll.run_paid", "payroll_run", run.getId(), "Marked payroll run as paid " + run.getName(), Map.of());
        return detail(run);
    }

    @Transactional
    public void delete(UUID id) {
        access.require("payroll:delete");
        PayrollRun run = load(id);
        run.requireDraft();
        lines.deleteRunLines(run.getCompanyId(), run.getId());
        runs.delete(load(id));
        audit.record("payroll.run_deleted", "payroll_run", run.getId(), "Deleted payroll run " + run.getName(), Map.of());
    }

    @Transactional(readOnly = true)
    public byte[] exportCsv(UUID id) {
        access.require("payroll:export");
        PayrollRun run = load(id);
        Csv csv = new Csv().row("employee_code", "employee_name", "base_salary", "allowance", "non_taxable_allowance",
                "standard_days", "paid_days", "earned_base", "bonus", "gross", "insurance", "dependents", "taxable_income",
                "income_tax", "other_deduction", "net", "note");
        for (PayrollLine l : lines.findByCompanyIdAndRunIdOrderByEmployeeCodeAsc(run.getCompanyId(), run.getId())) {
            csv.row(l.getEmployeeCode(), l.getEmployeeName(), l.getBaseSalary(), l.getAllowance(), l.getNonTaxableAllowance(),
                    l.getStandardDays(), l.getPaidDays(), l.getEarnedBase(), l.getBonus(), l.getGross(), l.getInsurance(),
                    l.getDependents(), l.getTaxableIncome(), l.getIncomeTax(), l.getOtherDeduction(), l.getNet(), l.getNote());
        }
        audit.record("payroll.run_exported", "payroll_run", run.getId(), "Exported payroll run " + run.getName(), Map.of());
        return csv.bytes();
    }

    // ---------------------------------------------------------------- self-service

    @Transactional(readOnly = true)
    public List<Payslip> myPayslips() {
        EmployeeRef me = employeeAccess.requireCurrentEmployee();
        UUID companyId = access.requireCompanyId();
        List<PayrollLine> mine = lines.payslips(companyId, me.id());
        Map<UUID, PayrollRun> runIdx = runs.findAllById(mine.stream().map(PayrollLine::getRunId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(PayrollRun::getId, r -> r));
        return mine.stream().map(l -> {
            PayrollRun r = runIdx.get(l.getRunId());
            return new Payslip(r.getId(), r.getName(), r.getPeriodStart(), r.getPeriodEnd(), r.getStatus().name(), r.getCurrency(),
                    LineView.of(l));
        }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long pendingApprovals(UUID companyId) {
        return runs.countByCompanyIdAndStatus(companyId, PayrollRun.Status.SUBMITTED);
    }

    // ----------------------------------------------------------------

    private void generateLines(PayrollRun run, Map<UUID, PayrollLine> previous) {
        UUID companyId = run.getCompanyId();
        PayrollCalculator.Policy policy = calculatorPolicy(loadPolicy(companyId));
        int scale = scale(run.getCurrency());
        List<EmployeeRef> employed = employees.employedBetween(companyId, run.getPeriodStart(), run.getPeriodEnd());
        Map<UUID, Compensation> comp = compensations.findByCompanyIdAndEmployeeIdIn(companyId,
                employed.stream().map(EmployeeRef::id).toList()).stream().collect(Collectors.toMap(Compensation::getEmployeeId, c -> c));
        List<PayrollLine> out = new ArrayList<>();
        for (EmployeeRef e : employed) {
            Compensation c = comp.get(e.id());
            if (c == null) continue;
            LocalDate from = e.hireDate().isAfter(run.getPeriodStart()) ? e.hireDate() : run.getPeriodStart();
            LocalDate to = e.terminationDate() != null && e.terminationDate().isBefore(run.getPeriodEnd())
                    ? e.terminationDate() : run.getPeriodEnd();
            BigDecimal employedDays = BigDecimal.valueOf(calendar.workingDays(companyId, from, to));
            LeaveDirectory.LeaveDays leaveDays = leave.approvedDays(companyId, e.id(), from, to);
            BigDecimal paid = run.getPaidDaysSource() == PayrollRun.PaidDaysSource.FULL
                    ? employedDays.subtract(leaveDays.unpaid())
                    : BigDecimal.valueOf(calendar.presentDays(companyId, e.id(), from, to)).add(leaveDays.paid()).min(employedDays);
            paid = paid.max(BigDecimal.ZERO);
            PayrollLine line = new PayrollLine(companyId, run.getId(), e.id());
            line.setInputs(e.code(), e.fullName(), c.getBaseSalary(), c.getAllowance(), c.getNonTaxableAllowance(),
                    c.getInsuranceSalary(), c.getDependents(), run.getStandardDays(), paid);
            PayrollLine prev = previous.get(e.id());
            if (prev != null) line.adjust(null, prev.getBonus(), prev.getOtherDeduction(), prev.getNote());
            line.recalculate(policy, scale);
            out.add(line);
        }
        lines.saveAll(out);
        lines.flush();
        refreshTotals(run);
    }

    private void refreshTotals(PayrollRun run) {
        List<PayrollLine> all = lines.findByCompanyIdAndRunIdOrderByEmployeeCodeAsc(run.getCompanyId(), run.getId());
        BigDecimal gross = BigDecimal.ZERO, ins = BigDecimal.ZERO, tax = BigDecimal.ZERO, net = BigDecimal.ZERO;
        for (PayrollLine l : all) {
            gross = gross.add(l.getGross());
            ins = ins.add(l.getInsurance());
            tax = tax.add(l.getIncomeTax());
            net = net.add(l.getNet());
        }
        run.setTotals(gross, ins, tax, net, all.size());
        runs.saveAndFlush(run);
    }

    private RunDetail detail(PayrollRun run) {
        UUID companyId = run.getCompanyId();
        List<PayrollLine> all = lines.findByCompanyIdAndRunIdOrderByEmployeeCodeAsc(companyId, run.getId());
        Set<UUID> withLine = all.stream().map(PayrollLine::getEmployeeId).collect(Collectors.toSet());
        List<MissingCompensation> missing = run.getStatus() != PayrollRun.Status.DRAFT ? List.of()
                : employees.employedBetween(companyId, run.getPeriodStart(), run.getPeriodEnd()).stream()
                        .filter(e -> !withLine.contains(e.id()))
                        .sorted(Comparator.comparing(EmployeeRef::code))
                        .map(e -> new MissingCompensation(e.id(), e.code(), e.fullName())).toList();
        return new RunDetail(runView(run, userNames(companyId, List.of(run))), all.stream().map(LineView::of).toList(), missing);
    }

    private Map<UUID, String> userNames(UUID companyId, List<PayrollRun> list) {
        Set<UUID> ids = new java.util.HashSet<>();
        list.forEach(r -> {
            if (r.getSubmittedBy() != null) ids.add(r.getSubmittedBy());
            if (r.getApprovedBy() != null) ids.add(r.getApprovedBy());
        });
        Map<UUID, String> out = new HashMap<>();
        members.find(companyId, ids).forEach((k, v) -> out.put(k, v.fullName()));
        return out;
    }

    private static RunView runView(PayrollRun r, Map<UUID, String> names) {
        return new RunView(r.getId(), r.getName(), r.getPeriodStart(), r.getPeriodEnd(), r.getStatus().name(),
                r.getPaidDaysSource().name(), r.getCurrency(), r.getStandardDays(), r.getTotalGross(), r.getTotalInsurance(),
                r.getTotalTax(), r.getTotalNet(), r.getEmployeeCount(), r.getCreatedBy(), r.getSubmittedBy(),
                names.get(r.getSubmittedBy()), r.getSubmittedAt(), r.getApprovedBy(), names.get(r.getApprovedBy()),
                r.getApprovedAt(), r.getPaidAt(), r.getRejectionNote(), r.getVersion() == null ? 0 : r.getVersion(), r.getCreatedAt());
    }

    private PayrollPolicy loadPolicy(UUID companyId) {
        return policies.findByCompanyId(companyId).orElseGet(() -> new PayrollPolicy(companyId));
    }

    private PayrollCalculator.Policy calculatorPolicy(PayrollPolicy p) {
        return new PayrollCalculator.Policy(p.getEmployeeInsuranceRate(), p.getInsuranceSalaryCap(), p.getPersonalDeduction(),
                p.getDependentDeduction(), brackets(p));
    }

    private List<PayrollCalculator.Bracket> brackets(PayrollPolicy p) {
        return json.readValue(p.getTaxBrackets(), new TypeReference<List<PayrollCalculator.Bracket>>() { });
    }

    private PolicyView policyView(PayrollPolicy p) {
        return new PolicyView(p.getEmployeeInsuranceRate(), p.getInsuranceSalaryCap(), p.getPersonalDeduction(),
                p.getDependentDeduction(), brackets(p), p.getVersion() == null ? 0 : p.getVersion());
    }

    static int scale(String currency) {
        try {
            int d = Currency.getInstance(currency).getDefaultFractionDigits();
            return d < 0 ? 2 : Math.min(d, 2);
        } catch (IllegalArgumentException e) {
            return 2;
        }
    }

    private static BigDecimal zero(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private void checkVersion(PayrollRun run, Long version) {
        if (version == null || version.longValue() != run.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The payroll run was modified by someone else. Reload and try again.");
        }
    }

    private PayrollRun load(UUID id) {
        return runs.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("payroll_run"));
    }
}
