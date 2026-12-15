package com.company.erp.modules.workflow.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.access.MemberDirectory;
import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.workflow.domain.Department;
import com.company.erp.modules.workflow.domain.RoleCode;
import com.company.erp.modules.workflow.domain.TeamMember;
import com.company.erp.modules.workflow.repository.TeamMemberRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

/** The operations team and the rights its positions give (who does, who may QC, who may approve). */
@Service
public class TeamService {

    public record MemberView(UUID userId, String name, String roleCode, String department, boolean canReview, boolean canApprove,
            boolean active) {
    }

    /** {@code singleApprover}: fewer than two people can approve, so work done by the only approver can never be approved. */
    public record TeamView(List<MemberView> members, MemberView me, boolean singleApprover) {
    }

    public record MemberCommand(RoleCode roleCode, Department department, boolean canReview, boolean canApprove, boolean active) {
    }

    private final TeamMemberRepository team;
    private final MemberDirectory members;
    private final CompanyDirectory companies;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;

    public TeamService(TeamMemberRepository team, MemberDirectory members, CompanyDirectory companies, AccessControl access,
            AuditPublisher audit, Clock clock) {
        this.team = team;
        this.members = members;
        this.companies = companies;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public TeamView view() {
        access.require("workflow:read");
        UUID companyId = access.requireCompanyId();
        List<TeamMember> all = team.findByCompanyId(companyId);
        Map<UUID, String> names = names(companyId, all.stream().map(TeamMember::getUserId).toList());
        List<MemberView> views = all.stream().map(m -> new MemberView(m.getUserId(), names.get(m.getUserId()), m.getRoleCode().name(),
                m.getDepartment().name(), m.isCanReview(), m.isCanApprove(), m.isActive()))
                .sorted(Comparator.comparing(MemberView::roleCode).thenComparing(MemberView::name, Comparator.nullsLast(String::compareTo)))
                .toList();
        UUID me = CurrentUser.id();
        return new TeamView(views, views.stream().filter(v -> v.userId().equals(me)).findFirst().orElse(null),
                all.stream().filter(TeamMember::mayApprove).count() < 2);
    }

    @Transactional
    public TeamView put(UUID userId, MemberCommand c) {
        access.require("workflow:manage");
        UUID companyId = access.requireCompanyId();
        if (!members.isActiveMember(companyId, userId)) {
            throw ErpException.badRequest("INVALID_MEMBER", "The user is not an active member of the company");
        }
        TeamMember m = team.findByCompanyIdAndUserId(companyId, userId).orElseGet(() -> new TeamMember(companyId, userId));
        m.configure(c.roleCode(), c.department(), c.canReview(), c.canApprove(), c.active());
        team.saveAndFlush(m);
        audit.record("workflow.team_updated", "workflow_team", userId, "Updated operations team member", Map.of("role", c.roleCode().name(),
                "canReview", c.canReview(), "canApprove", c.canApprove(), "active", c.active()));
        return view();
    }

    // ---------------------------------------------------------------- used by the other workflow services

    Map<UUID, TeamMember> index(UUID companyId) {
        return team.findByCompanyId(companyId).stream().collect(Collectors.toMap(TeamMember::getUserId, m -> m));
    }

    /** The current user as an active team member with the approval right. */
    TeamMember requireApprover(UUID companyId) {
        return team.findByCompanyIdAndUserId(companyId, CurrentUser.id()).filter(TeamMember::mayApprove)
                .orElseThrow(() -> ErpException.forbidden("APPROVER_REQUIRED", "Only a team member with the approval right can do this"));
    }

    TeamMember requireMember(UUID companyId) {
        return team.findByCompanyIdAndUserId(companyId, CurrentUser.id()).filter(TeamMember::isActive)
                .orElseThrow(() -> ErpException.forbidden("NOT_IN_TEAM", "You are not an active member of the operations team"));
    }

    Map<UUID, String> names(UUID companyId, List<UUID> userIds) {
        return members.find(companyId, userIds.stream().filter(x -> x != null).collect(Collectors.toSet())).values().stream()
                .collect(Collectors.toMap(MemberDirectory.MemberInfo::userId, i -> i.fullName() == null ? i.email() : i.fullName()));
    }

    /** Today in the company's time zone (deadlines are calendar days). */
    LocalDate today(UUID companyId) {
        String zone = companies.findById(companyId).map(CompanyDirectory.CompanySummary::timezone).orElse("Asia/Ho_Chi_Minh");
        return LocalDate.ofInstant(clock.instant(), ZoneId.of(zone));
    }
}
