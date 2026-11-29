package com.company.erp.modules.leave.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.access.MemberDirectory;
import com.company.erp.modules.attendance.WorkCalendar;
import com.company.erp.modules.company.CompanyCreatedEvent;
import com.company.erp.modules.employees.EmployeeAccess;
import com.company.erp.modules.employees.EmployeeDirectory;
import com.company.erp.modules.employees.EmployeeDirectory.EmployeeRef;
import com.company.erp.modules.leave.LeaveDirectory;
import com.company.erp.modules.leave.domain.LeaveRequest;
import com.company.erp.modules.leave.domain.LeaveType;
import com.company.erp.modules.leave.repository.LeaveRequestRepository;
import com.company.erp.modules.leave.repository.LeaveTypeRepository;
import com.company.erp.modules.organization.DepartmentAccess.DepartmentFilter;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.security.PermissionDeniedException;

/**
 * Leave requests and approval. Approvers need {@code leave:approve} for the employee's department and can
 * never decide their own requests. Quota checks are serialized per employee to prevent double booking.
 */
@Service
public class LeaveService implements LeaveDirectory {

    private static final UUID NONE = new UUID(0, 0);
    private static final BigDecimal HALF = new BigDecimal("0.5");
    private static final LocalDate MIN_DATE = LocalDate.of(1900, 1, 1);
    private static final LocalDate MAX_DATE = LocalDate.of(9999, 12, 31);

    public record LeaveTypeView(UUID id, String code, String name, boolean paid, BigDecimal annualQuota, String status,
            long version) {
        static LeaveTypeView of(LeaveType t) {
            return new LeaveTypeView(t.getId(), t.getCode(), t.getName(), t.isPaid(), t.getAnnualQuota(), t.getStatus().name(),
                    t.getVersion() == null ? 0 : t.getVersion());
        }
    }

    public record LeaveTypeCommand(String code, String name, boolean paid, BigDecimal annualQuota, LeaveType.Status status,
            Long version) {
    }

    public record RequestView(UUID id, UUID employeeId, String employeeCode, String employeeName, UUID leaveTypeId,
            String leaveTypeName, boolean paid, LocalDate startDate, LocalDate endDate, boolean halfDay, BigDecimal days,
            String reason, String status, UUID requestedBy, UUID decidedBy, String decidedByName, Instant decidedAt,
            String decisionNote, Instant createdAt, boolean canDecide, boolean canCancel, long version) {
    }

    public record CreateCommand(UUID employeeId, UUID leaveTypeId, LocalDate startDate, LocalDate endDate, boolean halfDay,
            String reason) {
    }

    public record Balance(UUID leaveTypeId, String code, String name, boolean paid, BigDecimal annualQuota,
            BigDecimal approved, BigDecimal pending, BigDecimal remaining) {
    }

    private final LeaveTypeRepository types;
    private final LeaveRequestRepository requests;
    private final EmployeeAccess employeeAccess;
    private final EmployeeDirectory employees;
    private final WorkCalendar calendar;
    private final MemberDirectory members;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;

    public LeaveService(LeaveTypeRepository types, LeaveRequestRepository requests, EmployeeAccess employeeAccess,
            EmployeeDirectory employees, WorkCalendar calendar, MemberDirectory members, AccessControl access,
            AuditPublisher audit, Clock clock) {
        this.types = types;
        this.requests = requests;
        this.employeeAccess = employeeAccess;
        this.employees = employees;
        this.calendar = calendar;
        this.members = members;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- types

    @EventListener
    void onCompanyCreated(CompanyCreatedEvent event) {
        types.save(new LeaveType(event.companyId(), "ANNUAL", "Nghỉ phép năm", true, new BigDecimal("12.0")));
        types.save(new LeaveType(event.companyId(), "SICK", "Nghỉ ốm (BHXH chi trả)", false, null));
        types.save(new LeaveType(event.companyId(), "UNPAID", "Nghỉ không lương", false, null));
    }

    @Transactional(readOnly = true)
    public List<LeaveTypeView> listTypes() {
        return types.findByCompanyIdOrderByNameAsc(access.requireCompanyId()).stream().map(LeaveTypeView::of).toList();
    }

    @Transactional
    public LeaveTypeView saveType(UUID id, LeaveTypeCommand cmd) {
        access.require("leave:manage");
        UUID companyId = access.requireCompanyId();
        LeaveType t;
        if (id == null) {
            t = new LeaveType(companyId, cmd.code(), cmd.name(), cmd.paid(), cmd.annualQuota());
        } else {
            t = types.findByIdAndCompanyId(id, companyId).orElseThrow(() -> ErpException.notFound("leave_type"));
            if (cmd.version() == null || cmd.version().longValue() != t.getVersion()) {
                throw ErpException.conflict("CONCURRENT_MODIFICATION", "The leave type was modified by someone else. Reload and try again.");
            }
        }
        if (types.codeTaken(companyId, cmd.code().trim(), t.getId())) {
            throw ErpException.conflict("LEAVE_TYPE_CODE_TAKEN", "Leave type code already exists");
        }
        t.update(cmd.code(), cmd.name(), cmd.paid(), cmd.annualQuota(), cmd.status());
        types.saveAndFlush(t);
        audit.record(id == null ? "leave_type.created" : "leave_type.updated", "leave_type", t.getId(),
                "Saved leave type " + t.getName(), Map.of("code", t.getCode()));
        return LeaveTypeView.of(t);
    }

    @Transactional
    public void deleteType(UUID id) {
        access.require("leave:manage");
        LeaveType t = types.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("leave_type"));
        try {
            types.delete(t);
            types.flush();
        } catch (DataIntegrityViolationException e) {
            throw ErpException.conflict("LEAVE_TYPE_IN_USE", "The leave type has requests; deactivate it instead");
        }
        audit.record("leave_type.deleted", "leave_type", t.getId(), "Deleted leave type " + t.getName(), Map.of("code", t.getCode()));
    }

    // ---------------------------------------------------------------- requests

    @Transactional
    public RequestView create(CreateCommand cmd) {
        UUID companyId = access.requireCompanyId();
        EmployeeRef employee;
        if (cmd.employeeId() == null) {
            employee = employeeAccess.requireCurrentEmployee();
        } else {
            employee = employeeAccess.load(cmd.employeeId());
            if (!employeeAccess.isSelf(employee)) employeeAccess.require("leave:create", employee);
        }
        if (employee.terminated()) {
            throw ErpException.unprocessable("EMPLOYEE_TERMINATED", "Leave cannot be requested for a terminated employee");
        }
        LeaveType type = types.findByIdAndCompanyId(cmd.leaveTypeId(), companyId)
                .orElseThrow(() -> ErpException.badRequest("INVALID_LEAVE_TYPE", "Leave type does not belong to this company"));
        if (type.getStatus() != LeaveType.Status.ACTIVE) {
            throw ErpException.unprocessable("LEAVE_TYPE_INACTIVE", "This leave type is no longer available");
        }
        LocalDate start = cmd.startDate();
        LocalDate end = cmd.halfDay() ? start : cmd.endDate();
        if (end == null || end.isBefore(start)) {
            throw ErpException.badRequest("INVALID_DATES", "End date must not be before start date");
        }
        if (start.getYear() != end.getYear()) {
            throw ErpException.unprocessable("LEAVE_CROSSES_YEAR", "Split leave that spans two years into one request per year");
        }
        int working = calendar.workingDays(companyId, start, end);
        if (working == 0) {
            throw ErpException.unprocessable("NO_WORKING_DAYS", "The selected period contains no working days");
        }
        BigDecimal days = cmd.halfDay() ? HALF : BigDecimal.valueOf(working);

        requests.lockEmployee(employee.id().toString());
        if (requests.overlaps(companyId, employee.id(), start, end)) {
            throw ErpException.conflict("LEAVE_OVERLAP", "Another pending or approved leave overlaps these dates");
        }
        if (type.getAnnualQuota() != null) {
            Balance b = balance(companyId, employee.id(), type, start.getYear());
            if (b.remaining().compareTo(days) < 0) {
                throw new ErpException(org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT, "LEAVE_QUOTA_EXCEEDED",
                        "Not enough leave balance", Map.of("remaining", b.remaining(), "requested", days));
            }
        }
        LeaveRequest r = requests.save(new LeaveRequest(companyId, employee.id(), type.getId(), start, end, cmd.halfDay(), days,
                cmd.reason(), CurrentUser.id()));
        audit.record("leave.requested", "leave_request", r.getId(), "Leave requested for " + employee.fullName(),
                Map.of("employeeId", employee.id().toString(), "type", type.getCode(), "days", days, "start", start.toString(),
                        "end", end.toString()));
        return view(r, Map.of(employee.id(), employee), Map.of(type.getId(), type));
    }

    @Transactional
    public RequestView decide(UUID id, boolean approve, String note) {
        LeaveRequest r = load(id);
        EmployeeRef employee = employeeAccess.load(r.getEmployeeId());
        employeeAccess.require("leave:approve", employee);
        if (employeeAccess.isSelf(employee)) {
            throw ErpException.unprocessable("SELF_APPROVAL_NOT_ALLOWED", "You cannot decide your own leave request");
        }
        if (!approve && (note == null || note.isBlank())) {
            throw ErpException.badRequest("REASON_REQUIRED", "A reason is required to reject a request");
        }
        LeaveType type = types.findByIdAndCompanyId(r.getLeaveTypeId(), r.getCompanyId()).orElseThrow();
        if (approve && type.getAnnualQuota() != null) {
            requests.lockEmployee(employee.id().toString());
            Balance b = balance(r.getCompanyId(), employee.id(), type, r.getStartDate().getYear());
            // the request itself is already counted as pending, so the balance must simply not be negative
            if (b.remaining().signum() < 0) {
                throw ErpException.unprocessable("LEAVE_QUOTA_EXCEEDED", "Not enough leave balance");
            }
        }
        r.decide(approve, CurrentUser.id(), clock.instant(), note);
        requests.saveAndFlush(r);
        audit.record(approve ? "leave.approved" : "leave.rejected", "leave_request", r.getId(),
                (approve ? "Approved" : "Rejected") + " leave of " + employee.fullName(),
                Map.of("employeeId", employee.id().toString(), "days", r.getDays()));
        return view(r, Map.of(employee.id(), employee), Map.of(type.getId(), type));
    }

    @Transactional
    public RequestView cancel(UUID id, String note) {
        LeaveRequest r = load(id);
        EmployeeRef employee = employeeAccess.load(r.getEmployeeId());
        boolean self = employeeAccess.isSelf(employee);
        boolean approver = employeeAccess.can("leave:approve", employee);
        if (r.getStatus() == LeaveRequest.Status.PENDING) {
            if (!self && !approver && !employeeAccess.can("leave:update", employee)) throw new PermissionDeniedException("leave:update");
        } else if (r.getStatus() == LeaveRequest.Status.APPROVED) {
            // revoking an approved leave is an approver decision, never self-service
            if (!approver || self) throw new PermissionDeniedException("leave:approve");
        }
        r.cancel(CurrentUser.id(), clock.instant(), note);
        requests.saveAndFlush(r);
        audit.record("leave.cancelled", "leave_request", r.getId(), "Cancelled leave of " + employee.fullName(),
                Map.of("employeeId", employee.id().toString()));
        LeaveType type = types.findByIdAndCompanyId(r.getLeaveTypeId(), r.getCompanyId()).orElseThrow();
        return view(r, Map.of(employee.id(), employee), Map.of(type.getId(), type));
    }

    @Transactional(readOnly = true)
    public PageResponse<RequestView> list(LeaveRequest.Status status, UUID employeeId, UUID departmentId, LocalDate from,
            LocalDate to, Pageable pageable) {
        DepartmentFilter filter = employeeAccess.requireAny("leave:read");
        return search(filter, status, employeeId, departmentId, from, to, pageable);
    }

    /** Pending requests the current user may decide (excluding their own). */
    @Transactional(readOnly = true)
    public PageResponse<RequestView> approvals(Pageable pageable) {
        DepartmentFilter filter = employeeAccess.requireAny("leave:approve");
        UUID me = employeeAccess.currentEmployee().map(EmployeeRef::id).orElse(null);
        UUID companyId = access.requireCompanyId();
        Map<UUID, EmployeeRef> visible = visible(companyId, filter, null);
        if (me != null) visible.remove(me);
        var page = requests.search(companyId, LeaveRequest.Status.PENDING, null, MIN_DATE, MAX_DATE, true,
                visible.isEmpty() ? Set.of(NONE) : visible.keySet(), pageable);
        Map<UUID, LeaveType> typeIdx = typeIndex(companyId);
        return PageResponse.of(page, r -> view(r, visible, typeIdx));
    }

    @Transactional(readOnly = true)
    public PageResponse<RequestView> mine(LeaveRequest.Status status, Pageable pageable) {
        EmployeeRef me = employeeAccess.requireCurrentEmployee();
        UUID companyId = access.requireCompanyId();
        var page = requests.search(companyId, status, me.id(), MIN_DATE, MAX_DATE, false, Set.of(NONE), pageable);
        Map<UUID, LeaveType> typeIdx = typeIndex(companyId);
        return PageResponse.of(page, r -> view(r, Map.of(me.id(), me), typeIdx));
    }

    @Transactional(readOnly = true)
    public List<Balance> balances(UUID employeeId, int year) {
        UUID companyId = access.requireCompanyId();
        EmployeeRef employee = employeeId == null ? employeeAccess.requireCurrentEmployee() : employeeAccess.load(employeeId);
        if (!employeeAccess.isSelf(employee)) employeeAccess.require("leave:read", employee);
        return types.findByCompanyIdOrderByNameAsc(companyId).stream()
                .filter(t -> t.getStatus() == LeaveType.Status.ACTIVE)
                .map(t -> balance(companyId, employee.id(), t, year)).toList();
    }

    // ---------------------------------------------------------------- LeaveDirectory

    @Override
    @Transactional(readOnly = true)
    public LeaveDays approvedDays(UUID companyId, UUID employeeId, LocalDate from, LocalDate to) {
        Map<UUID, LeaveType> typeIdx = typeIndex(companyId);
        BigDecimal paid = BigDecimal.ZERO;
        BigDecimal unpaid = BigDecimal.ZERO;
        for (LeaveRequest r : requests.approvedOverlapping(companyId, employeeId, from, to)) {
            BigDecimal d;
            if (r.isHalfDay()) {
                d = HALF;
            } else {
                LocalDate s = r.getStartDate().isBefore(from) ? from : r.getStartDate();
                LocalDate e = r.getEndDate().isAfter(to) ? to : r.getEndDate();
                d = BigDecimal.valueOf(calendar.workingDays(companyId, s, e));
            }
            LeaveType t = typeIdx.get(r.getLeaveTypeId());
            if (t != null && t.isPaid()) paid = paid.add(d);
            else unpaid = unpaid.add(d);
        }
        return new LeaveDays(paid, unpaid);
    }

    @Override
    @Transactional(readOnly = true)
    public long pendingCount(UUID companyId) {
        return requests.countByCompanyIdAndStatus(companyId, LeaveRequest.Status.PENDING);
    }

    // ----------------------------------------------------------------

    private Balance balance(UUID companyId, UUID employeeId, LeaveType t, int year) {
        LocalDate from = LocalDate.of(year, 1, 1);
        LocalDate to = LocalDate.of(year, 12, 31);
        BigDecimal approved = requests.sumDays(companyId, employeeId, t.getId(), LeaveRequest.Status.APPROVED, from, to);
        BigDecimal pending = requests.sumDays(companyId, employeeId, t.getId(), LeaveRequest.Status.PENDING, from, to);
        BigDecimal remaining = t.getAnnualQuota() == null ? null : t.getAnnualQuota().subtract(approved).subtract(pending);
        return new Balance(t.getId(), t.getCode(), t.getName(), t.isPaid(), t.getAnnualQuota(), approved, pending, remaining);
    }

    private PageResponse<RequestView> search(DepartmentFilter filter, LeaveRequest.Status status, UUID employeeId,
            UUID departmentId, LocalDate from, LocalDate to, Pageable pageable) {
        UUID companyId = access.requireCompanyId();
        Map<UUID, EmployeeRef> visible = visible(companyId, filter, departmentId);
        boolean restrict = !filter.all() || departmentId != null;
        var page = requests.search(companyId, status, employeeId, from == null ? MIN_DATE : from, to == null ? MAX_DATE : to, restrict,
                visible.isEmpty() ? Set.of(NONE) : visible.keySet(), pageable);
        Map<UUID, EmployeeRef> idx = restrict ? visible : employees.findAll(companyId,
                page.getContent().stream().map(LeaveRequest::getEmployeeId).collect(Collectors.toSet()));
        Map<UUID, LeaveType> typeIdx = typeIndex(companyId);
        return PageResponse.of(page, r -> view(r, idx, typeIdx));
    }

    private Map<UUID, EmployeeRef> visible(UUID companyId, DepartmentFilter filter, UUID departmentId) {
        Collection<UUID> departments = filter.all() ? null : filter.ids();
        if (departmentId != null) {
            if (!filter.allows(departmentId)) return new HashMap<>();
            departments = Set.of(departmentId);
        }
        return employees.list(companyId, departments).stream()
                .collect(Collectors.toMap(EmployeeRef::id, e -> e, (a, b) -> a, HashMap::new));
    }

    private Map<UUID, LeaveType> typeIndex(UUID companyId) {
        return types.findByCompanyIdOrderByNameAsc(companyId).stream().collect(Collectors.toMap(LeaveType::getId, t -> t));
    }

    private LeaveRequest load(UUID id) {
        return requests.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("leave_request"));
    }

    private RequestView view(LeaveRequest r, Map<UUID, EmployeeRef> employeesIdx, Map<UUID, LeaveType> typeIdx) {
        EmployeeRef e = employeesIdx.get(r.getEmployeeId());
        if (e == null) e = employees.find(r.getCompanyId(), r.getEmployeeId()).orElse(null);
        LeaveType t = typeIdx.get(r.getLeaveTypeId());
        String decidedByName = r.getDecidedBy() == null ? null
                : members.find(r.getCompanyId(), List.of(r.getDecidedBy())).values().stream().findFirst()
                        .map(MemberDirectory.MemberInfo::fullName).orElse(null);
        boolean self = e != null && employeeAccess.isSelf(e);
        boolean approver = e != null && employeeAccess.can("leave:approve", e);
        boolean canDecide = r.getStatus() == LeaveRequest.Status.PENDING && approver && !self;
        boolean canCancel = (r.getStatus() == LeaveRequest.Status.PENDING && (self || approver))
                || (r.getStatus() == LeaveRequest.Status.APPROVED && approver && !self);
        return new RequestView(r.getId(), r.getEmployeeId(), e == null ? null : e.code(), e == null ? null : e.fullName(),
                r.getLeaveTypeId(), t == null ? null : t.getName(), t != null && t.isPaid(), r.getStartDate(), r.getEndDate(),
                r.isHalfDay(), r.getDays(), r.getReason(), r.getStatus().name(), r.getRequestedBy(), r.getDecidedBy(),
                decidedByName, r.getDecidedAt(), r.getDecisionNote(), r.getCreatedAt(), canDecide, canCancel,
                r.getVersion() == null ? 0 : r.getVersion());
    }
}
