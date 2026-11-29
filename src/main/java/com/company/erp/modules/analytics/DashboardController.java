package com.company.erp.modules.analytics;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.access.MemberStatistics;
import com.company.erp.modules.attendance.AttendanceStatistics;
import com.company.erp.modules.audit.AuditQueries;
import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.employees.EmployeeDirectory;
import com.company.erp.modules.leave.LeaveDirectory;
import com.company.erp.modules.payroll.PayrollStatistics;
import com.company.erp.modules.projects.ProjectDirectory;
import com.company.erp.modules.sales.SalesStatistics;
import com.company.erp.modules.tasks.TaskStatistics;
import com.company.erp.shared.security.AccessControl;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Company dashboard built only from real data of implemented modules. Each block is included only if the user
 * holds the corresponding read permission (null otherwise); modules that do not exist yet are absent, not faked.
 */
@RestController
@RequestMapping("/api/v1/dashboard")
@Tag(name = "Dashboard")
class DashboardController {

    record Hr(EmployeeDirectory.Stats employees, Long pendingLeaveRequests, Long checkedInToday) {
    }

    record Work(long myOpenTasks, long myOverdueTasks, long activeProjects) {
    }

    record Summary(UUID companyId, String companyName, String baseCurrency, MemberStatistics.Stats members,
            CompanyDirectory.BranchStats branches, double mfaAdoptionRate, Hr hr, Work work, Long payrollAwaitingApproval,
            List<SalesStatistics.StoreSales> sales30d, List<AuditQueries.AuditEntry> recentActivity, Instant generatedAt) {
    }

    private final AccessControl access;
    private final MemberStatistics memberStats;
    private final CompanyDirectory companies;
    private final AuditQueries audit;
    private final EmployeeDirectory employees;
    private final LeaveDirectory leave;
    private final AttendanceStatistics attendance;
    private final PayrollStatistics payroll;
    private final ProjectDirectory projects;
    private final TaskStatistics tasks;
    private final SalesStatistics sales;

    DashboardController(AccessControl access, MemberStatistics memberStats, CompanyDirectory companies, AuditQueries audit,
            EmployeeDirectory employees, LeaveDirectory leave, AttendanceStatistics attendance, PayrollStatistics payroll,
            ProjectDirectory projects, TaskStatistics tasks, SalesStatistics sales) {
        this.access = access;
        this.memberStats = memberStats;
        this.companies = companies;
        this.audit = audit;
        this.employees = employees;
        this.leave = leave;
        this.attendance = attendance;
        this.payroll = payroll;
        this.projects = projects;
        this.tasks = tasks;
        this.sales = sales;
    }

    @GetMapping("/summary")
    @Operation(summary = "Company dashboard KPIs from implemented modules")
    @Transactional(readOnly = true)
    public Summary summary() {
        access.require("dashboard:read");
        UUID companyId = access.requireCompanyId();
        var company = companies.findById(companyId).orElseThrow();
        var stats = memberStats.forCompany(companyId);
        double mfaRate = stats.activeMembers() == 0 ? 0 : (double) stats.mfaEnabledMembers() / stats.activeMembers();
        List<AuditQueries.AuditEntry> recent = access.has("audit:read") ? audit.recent(companyId) : List.of();
        Hr hr = access.has("employee:read")
                ? new Hr(employees.stats(companyId), access.has("leave:read") ? leave.pendingCount(companyId) : null,
                        access.has("attendance:read") ? attendance.checkedInToday(companyId) : null)
                : null;
        LocalDate today = LocalDate.now(ZoneId.of(company.timezone()));
        Work work = new Work(tasks.myOpenTasks(companyId), tasks.myOverdueTasks(companyId, today),
                access.has("project:read") ? projects.countActive(companyId) : visibleActive());
        Long payrollPending = access.has("payroll:approve") ? payroll.pendingApprovals(companyId) : null;
        // company-wide sales only for company-wide order readers (store-scoped users see their stores on the sync dashboard)
        List<SalesStatistics.StoreSales> sales30d = access.has("order:read")
                ? sales.byStore(companyId, Instant.now().minus(java.time.Duration.ofDays(30)), Instant.now()) : null;
        return new Summary(companyId, company.name(), company.baseCurrency(), stats, companies.branchStats(companyId),
                Math.round(mfaRate * 1000) / 1000.0, hr, work, payrollPending, sales30d, recent, Instant.now());
    }

    private long visibleActive() {
        var visible = projects.visibleProjectIds();
        if (visible == null) return 0;
        return projects.find(visible).values().stream().filter(p -> "ACTIVE".equals(p.status())).count();
    }
}
