package com.company.erp.modules.workflow.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.products.ProductCatalog;
import com.company.erp.modules.workflow.application.WorkflowTaskService.TaskView;
import com.company.erp.modules.workflow.domain.C2Gate;
import com.company.erp.modules.workflow.domain.C2Item;
import com.company.erp.modules.workflow.domain.C2Status;
import com.company.erp.modules.workflow.domain.C3Code;
import com.company.erp.modules.workflow.domain.C3Item;
import com.company.erp.modules.workflow.domain.C3Status;
import com.company.erp.modules.workflow.domain.Department;
import com.company.erp.modules.workflow.domain.Escalation;
import com.company.erp.modules.workflow.domain.LaunchDecision;
import com.company.erp.modules.workflow.domain.Question;
import com.company.erp.modules.workflow.domain.RoleCode;
import com.company.erp.modules.workflow.domain.TaskStatus;
import com.company.erp.modules.workflow.domain.TeamMember;
import com.company.erp.modules.workflow.domain.WorkflowProduct;
import com.company.erp.modules.workflow.domain.WorkflowTask;
import com.company.erp.modules.workflow.repository.C2ItemRepository;
import com.company.erp.modules.workflow.repository.C3ItemRepository;
import com.company.erp.modules.workflow.repository.ChangeRepository;
import com.company.erp.modules.workflow.repository.QuestionRepository;
import com.company.erp.modules.workflow.repository.WorkflowProductRepository;
import com.company.erp.modules.workflow.repository.WorkflowTaskRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

/**
 * Products of the operations pipeline and their C2 hand-off gate (F01 tab 06): complete only with all 13 items, at least one
 * real SKU, no open question, and the approval of someone other than the person who submitted it. The C3 Go-Live gate (F27
 * tabs 05 / 06, SYS-06) follows: every department confirms its own items with evidence, web and ads are approved separately,
 * and the director decides GO / GO_ORGANIC / HOLD / NO_GO.
 */
@Service
public class WorkflowProductService {

    static final int ITEMS = 13;
    private static final int SKU_ITEM = 3;
    /** C2-09 selling price and C2-13 go-ahead belong to management. */
    private static final Set<Integer> MANAGEMENT_ITEMS = Set.of(9, 13);
    /** Forms a Go-Live item may point to (F27 list "C3 Evidence"). */
    private static final Set<String> EVIDENCE_FORMS = Set.of("F04", "F06", "F07", "F08", "F12", "F13", "F14", "F16", "F17", "F18", "F19", "F20", "F21",
            "F23", "F26", "F27");

    public record ProductCommand(String code, String name, UUID erpProductId, UUID ownerUserId, LocalDate targetLaunch, String note, Long version) {
    }

    public record ProductRow(UUID id, String code, String name, String ownerName, LocalDate targetLaunch, String c2Status, int c2Ok,
            int openQuestions, String stage, int tasks, int done, int blocked, int overdue, int c3Ok, String launchDecision) {
    }

    public record ItemView(int itemNo, String status, String note, String updatedByName, Instant updatedAt, boolean editable) {
    }

    public record QuestionView(UUID id, String question, String askedTo, String askedByName, Instant askedAt, String answer,
            String answeredByName, Instant answeredAt) {
    }

    public record C3ItemView(String code, String department, String status, String evidenceForm, String evidence, String note, String checkedByName,
            Instant checkedAt, boolean editable) {
    }

    /** {@code webReady} / {@code adsReady}: the items allow the approval. {@code criticalIssues} keep the product from being launched. */
    public record C3View(List<C3ItemView> items, boolean webReady, boolean adsReady, List<String> criticalIssues, String preparedByName, Instant preparedAt,
            String webApprovedByName, Instant webApprovedAt, String adsApprovedByName, Instant adsApprovedAt, String decision, String reason,
            LocalDate reviewDate, String decidedByName, Instant decidedAt, boolean canSubmit, boolean canApproveWeb, boolean canApproveAds,
            boolean canDecide) {
    }

    /** {@code missing}: codes of what still keeps C2 from being submitted. */
    public record ProductDetail(ProductRow product, UUID erpProductId, String erpProductName, int skuCount, UUID ownerUserId, String note,
            List<ItemView> items, List<QuestionView> questions, List<String> missing, String submittedByName, Instant submittedAt,
            String approvedByName, Instant approvedAt, boolean webEligible, boolean adsEligible, C3View c3, List<TaskView> tasks,
            boolean canSubmit, boolean canApprove, boolean canReopen, long version) {
    }

    private final WorkflowProductRepository products;
    private final C2ItemRepository items;
    private final C3ItemRepository c3Items;
    private final IssueService issues;
    private final ChangeRepository changes;
    private final WorkflowNotifier notify;
    private final QuestionRepository questions;
    private final WorkflowTaskRepository tasks;
    private final WorkflowTaskService taskService;
    private final TeamService team;
    private final ProductCatalog catalog;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;

    public WorkflowProductService(WorkflowProductRepository products, C2ItemRepository items, C3ItemRepository c3Items, IssueService issues, ChangeRepository changes, WorkflowNotifier notify,
            QuestionRepository questions, WorkflowTaskRepository tasks, WorkflowTaskService taskService, TeamService team, ProductCatalog catalog, AccessControl access,
            AuditPublisher audit, Clock clock) {
        this.products = products;
        this.items = items;
        this.c3Items = c3Items;
        this.issues = issues;
        this.changes = changes;
        this.notify = notify;
        this.questions = questions;
        this.tasks = tasks;
        this.taskService = taskService;
        this.team = team;
        this.catalog = catalog;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ProductRow> list() {
        access.require("workflow:read");
        UUID companyId = access.requireCompanyId();
        return rows(companyId, products.findByCompanyIdOrderByCodeAsc(companyId));
    }

    @Transactional(readOnly = true)
    public ProductDetail get(UUID id) {
        access.require("workflow:read");
        return detail(products.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("workflow_product")));
    }

    @Transactional
    public ProductDetail create(ProductCommand c) {
        access.require("workflow:manage");
        return detail(add(access.requireCompanyId(), c));
    }

    WorkflowProduct add(UUID companyId, ProductCommand c) {
        if (products.codeTaken(companyId, c.code().trim())) throw ErpException.conflict("PRODUCT_CODE_TAKEN", "Product ID already exists");
        checkLinks(companyId, c);
        WorkflowProduct p = new WorkflowProduct(companyId, c.code(), c.name());
        p.edit(c.name(), c.erpProductId(), c.ownerUserId(), c.targetLaunch(), c.note());
        products.saveAndFlush(p);
        Instant now = clock.instant();
        for (int i = 1; i <= ITEMS; i++) items.save(new C2Item(companyId, p.getId(), i, now));
        items.flush();
        record("created", p, "Created product " + p.getCode(), Map.of());
        return p;
    }

    @Transactional
    public ProductDetail update(UUID id, ProductCommand c) {
        access.require("workflow:manage");
        WorkflowProduct p = lock(id);
        if (c.version() == null || c.version().longValue() != p.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The product was modified by someone else. Reload and try again.");
        }
        checkLinks(p.getCompanyId(), c);
        if (!java.util.Objects.equals(c.erpProductId(), p.getErpProductId())) {
            p.c2Edited(); // the SKUs are part of the hand-off
            if (c.erpProductId() == null) {
                items.findByProductIdOrderByItemNo(p.getId()).stream().filter(i -> i.getItemNo() == SKU_ITEM && i.getStatus() == C2Status.OK)
                        .forEach(i -> i.set(C2Status.MISSING, "Đã bỏ liên kết sản phẩm ERP", CurrentUser.id(), clock.instant()));
            }
        }
        p.edit(c.name(), c.erpProductId(), c.ownerUserId(), c.targetLaunch(), c.note());
        products.saveAndFlush(p);
        record("updated", p, "Updated product " + p.getCode(), Map.of());
        return detail(p);
    }

    // ---------------------------------------------------------------- C2

    @Transactional
    public ProductDetail setItem(UUID id, int itemNo, C2Status status, String note) {
        access.require("workflow:update");
        WorkflowProduct p = lock(id);
        team.requireMember(p.getCompanyId());
        if (itemNo < 1 || itemNo > ITEMS || status == null) throw ErpException.badRequest("INVALID_ITEM", "Unknown C2 item");
        if (status == C2Status.NA && itemNo != 4) throw ErpException.badRequest("NA_NOT_ALLOWED", "Only C2-04 (personalisation) can be N/A");
        if (status == C2Status.MISSING && (note == null || note.isBlank())) throw ErpException.badRequest("MISSING_NO_NOTE", "Say what is missing");
        if (MANAGEMENT_ITEMS.contains(itemNo)) team.requireApprover(p.getCompanyId());
        if (itemNo == SKU_ITEM && status == C2Status.OK && skuCount(p) == 0) {
            throw ErpException.unprocessable("SKU_OK_BUT_NO_ROWS", "Link an ERP product that has at least one SKU first");
        }
        p.c2Edited();
        C2Item item = items.findByProductIdOrderByItemNo(p.getId()).get(itemNo - 1);
        String before = item.getStatus().name();
        item.set(status, note, CurrentUser.id(), clock.instant());
        items.saveAndFlush(item);
        products.saveAndFlush(p);
        record("c2_item_set", p, "C2-%02d of %s: %s".formatted(itemNo, p.getCode(), status), Map.of("item", itemNo, "from", before, "to", status.name()));
        return detail(p);
    }

    @Transactional
    public ProductDetail ask(UUID id, String question, String askedTo) {
        access.require("workflow:update");
        WorkflowProduct p = lock(id);
        team.requireMember(p.getCompanyId());
        p.c2Edited();
        products.save(p);
        questions.saveAndFlush(new Question(p.getCompanyId(), p.getId(), question, askedTo, CurrentUser.id(), clock.instant()));
        record("question_asked", p, "New question about " + p.getCode(), Map.of("askedTo", askedTo.trim()));
        // "asked to" is free text; the product's owner sees to it, or R&D when it has none
        notify.product("C2_QUESTION", p, p.getOwnerUserId() != null ? Set.of(p.getOwnerUserId()) : notify.members(p.getCompanyId(), m -> m.getDepartment() == Department.RND),
                question);
        return detail(p);
    }

    @Transactional
    public ProductDetail answer(UUID questionId, String answer) {
        access.require("workflow:update");
        UUID companyId = access.requireCompanyId();
        team.requireMember(companyId);
        Question q = questions.findByIdAndCompanyId(questionId, companyId).orElseThrow(() -> ErpException.notFound("question"));
        if (!q.open()) throw ErpException.unprocessable("INVALID_STATUS", "The question was already answered");
        q.answer(answer, CurrentUser.id(), clock.instant());
        questions.saveAndFlush(q);
        WorkflowProduct p = products.findByIdAndCompanyId(q.getProductId(), companyId).orElseThrow();
        record("question_answered", p, "Answered a question about " + p.getCode(), Map.of());
        if (q.getAskedBy() != null) notify.product("C2_ANSWERED", p, Set.of(q.getAskedBy()), answer);
        return detail(p);
    }

    @Transactional
    public ProductDetail submitC2(UUID id) {
        access.require("workflow:update");
        WorkflowProduct p = lock(id);
        team.requireMember(p.getCompanyId());
        requireComplete(p);
        p.submitC2(CurrentUser.id(), clock.instant());
        products.saveAndFlush(p);
        record("c2_submitted", p, "Submitted C2 of " + p.getCode(), Map.of());
        notify.product("C2_SUBMITTED", p, notify.approvers(p.getCompanyId()), null);
        return detail(p);
    }

    /** Completes the gate and releases every task that waited for it. */
    @Transactional
    public ProductDetail approveC2(UUID id) {
        access.require("workflow:update");
        WorkflowProduct p = lock(id);
        team.requireApprover(p.getCompanyId());
        requireComplete(p);
        p.approveC2(CurrentUser.id(), clock.instant());
        products.saveAndFlush(p);
        record("c2_approved", p, "C2 of " + p.getCode() + " complete", Map.of());
        Set<UUID> people = taskService.onC2Complete(p);
        people.addAll(Arrays.asList(p.getC2SubmittedBy(), p.getOwnerUserId()));
        notify.product("C2_APPROVED", p, people, null);
        return detail(p);
    }

    /** Rejects the submission or reopens a completed gate; running content / image / web / ads work stops. */
    @Transactional
    public ProductDetail reopenC2(UUID id, String reason) {
        access.require("workflow:update");
        WorkflowProduct p = lock(id);
        team.requireApprover(p.getCompanyId());
        if (reason == null || reason.isBlank()) throw ErpException.badRequest("REASON_REQUIRED", "A reason is required");
        boolean wasComplete = p.c2Complete();
        UUID submitter = p.getC2SubmittedBy();
        p.reopenC2();
        products.saveAndFlush(p);
        record("c2_reopened", p, (wasComplete ? "Reopened" : "Rejected") + " C2 of " + p.getCode(), Map.of("reason", reason.trim()));
        Set<UUID> people = wasComplete ? taskService.onC2Reopened(p) : new java.util.HashSet<>();
        people.addAll(Arrays.asList(submitter, p.getOwnerUserId()));
        notify.product(wasComplete ? "C2_REOPENED" : "C2_REJECTED", p, people, reason);
        return detail(p);
    }

    // ---------------------------------------------------------------- C3 Go-Live

    /** A department confirms its own item; an approver may set any. Approvals the new state no longer supports fall. */
    @Transactional
    public ProductDetail setC3Item(UUID id, C3Code code, C3Status status, String form, String evidence, String note) {
        access.require("workflow:update");
        WorkflowProduct p = lock(id);
        TeamMember me = team.requireMember(p.getCompanyId());
        if (!mayConfirm(code, me)) throw ErpException.forbidden("C3_WRONG_DEPARTMENT", "Only the responsible department or an approver can confirm this item");
        if (!p.c2Complete()) throw ErpException.unprocessable("C2_NOT_COMPLETE", "C2 must be complete first");
        if (status == C3Status.NA && !code.mayBeNa()) throw ErpException.badRequest("C3_NA_NOT_ALLOWED", "Only W2 and W4 can be N/A");
        if (status == C3Status.PASS && (form == null || !EVIDENCE_FORMS.contains(form) || evidence == null || evidence.isBlank())) {
            throw ErpException.badRequest("PASS_NO_EVIDENCE", "A passed item needs the form and the link or row that proves it");
        }
        if ((status == C3Status.FAIL || status == C3Status.NA) && (note == null || note.isBlank())) {
            throw ErpException.badRequest("NOTE_REQUIRED", "Explain why");
        }
        Map<C3Code, C3Item> list = c3(p);
        C3Item item = list.computeIfAbsent(code, c -> new C3Item(p.getCompanyId(), p.getId(), c));
        item.set(status, form, evidence, note, me.getUserId(), clock.instant());
        c3Items.saveAndFlush(item);
        LaunchDecision before = p.getLaunchDecision();
        p.c3Changed(C3Code.complete(c -> status(list, c), false), C3Code.complete(c -> status(list, c), true));
        products.saveAndFlush(p);
        record("c3_item_set", p, "C3 %s of %s: %s".formatted(code, p.getCode(), status), Map.of("item", code.name(), "to", status.name()));
        if (before != p.getLaunchDecision()) {
            record("launch_revoked", p, "Launch decision of " + p.getCode() + " fell from " + before + " because " + code + " no longer passes",
                    Map.of("from", before.name(), "to", p.getLaunchDecision() == null ? "NONE" : p.getLaunchDecision().name()));
            notify.product("LAUNCH_REVOKED", p, notify.members(p.getCompanyId(), m -> true), code + (note == null ? "" : ": " + note));
        }
        return detail(p);
    }

    /** Asks for approval; whoever does cannot approve or decide the launch. */
    @Transactional
    public ProductDetail submitC3(UUID id) {
        access.require("workflow:update");
        WorkflowProduct p = lock(id);
        team.requireMember(p.getCompanyId());
        requireC3(p, false);
        p.submitC3(CurrentUser.id(), clock.instant());
        notify.product("C3_SUBMITTED", p, notify.approvers(p.getCompanyId()), null);
        return savedC3("c3_submitted", p, Map.of());
    }

    @Transactional
    public ProductDetail approveC3(UUID id, boolean ads) {
        access.require("workflow:update");
        WorkflowProduct p = lock(id);
        team.requireApprover(p.getCompanyId());
        requireC3(p, ads);
        if (ads) p.approveAds(CurrentUser.id(), clock.instant());
        else p.approveWeb(CurrentUser.id(), clock.instant());
        Set<UUID> people = notify.leaders(p.getCompanyId(), Escalation.DIRECTOR);
        people.add(p.getC3PreparedBy());
        notify.product(ads ? "C3_ADS_APPROVED" : "C3_WEB_APPROVED", p, people, null);
        return savedC3(ads ? "ads_approved" : "web_approved", p, Map.of());
    }

    @Transactional
    public ProductDetail decideLaunch(UUID id, LaunchDecision decision, String reason, LocalDate reviewDate) {
        access.require("workflow:update");
        WorkflowProduct p = lock(id);
        TeamMember me = team.requireApprover(p.getCompanyId());
        if (!mayDecideLaunch(p.getCompanyId(), me)) throw ErpException.forbidden("DIRECTOR_REQUIRED", "The director decides about the launch");
        if (!p.c2Complete()) throw ErpException.unprocessable("C2_NOT_COMPLETE", "C2 must be complete first");
        if (reason == null || reason.isBlank()) throw ErpException.badRequest("REASON_REQUIRED", "A reason is required");
        if (decision == LaunchDecision.HOLD && (reviewDate == null || reviewDate.isBefore(team.today(p.getCompanyId())))) {
            throw ErpException.badRequest("REVIEW_DATE_REQUIRED", "Say when the decision is reviewed");
        }
        if (decision == LaunchDecision.GO || decision == LaunchDecision.GO_ORGANIC) {
            List<String> critical = issues.openCritical(p.getId());
            if (!critical.isEmpty()) throw ErpException.unprocessable("CRITICAL_ISSUES_OPEN", "Critical issues are still open: " + String.join(", ", critical));
            List<String> unfinished = changes.unfinishedCritical(p.getId());
            if (!unfinished.isEmpty()) throw ErpException.unprocessable("CRITICAL_CHANGES_OPEN", "Critical changes are not carried through yet: " + String.join(", ", unfinished));
        }
        p.decideLaunch(decision, reason, reviewDate, me.getUserId(), clock.instant());
        notify.product("LAUNCH_" + decision, p, notify.members(p.getCompanyId(), m -> true), reason);
        return savedC3("launch_decided", p, Map.of("decision", decision.name(), "reason", reason.trim()));
    }

    private ProductDetail savedC3(String action, WorkflowProduct p, Map<String, Object> details) {
        products.saveAndFlush(p);
        record(action, p, p.getCode() + ": " + action.replace('_', ' '), details);
        return detail(p);
    }

    private void requireC3(WorkflowProduct p, boolean ads) {
        Map<C3Code, C3Item> list = c3(p);
        if (!C3Code.complete(c -> status(list, c), ads)) {
            throw ErpException.unprocessable(ads ? "ADS_APPROVED_NOT_ELIGIBLE" : "PUBLISH_APPROVED_NOT_ELIGIBLE", ads ? "All 19 items must pass first" : "Items M1 to W4 must pass first");
        }
    }

    private Map<C3Code, C3Item> c3(WorkflowProduct p) {
        Map<C3Code, C3Item> m = new java.util.EnumMap<>(C3Code.class);
        c3Items.findByProductId(p.getId()).forEach(i -> m.put(i.getItemCode(), i));
        return m;
    }

    private static C3Status status(Map<C3Code, C3Item> list, C3Code c) {
        return list.containsKey(c) ? list.get(c).getStatus() : C3Status.PENDING;
    }

    private static boolean mayConfirm(C3Code code, TeamMember me) {
        return me.mayApprove() || code.department() != null && code.department() == me.getDepartment();
    }

    /** The director; any approver when the team has no director who can approve. */
    private boolean mayDecideLaunch(UUID companyId, TeamMember me) {
        return me.mayApprove() && (me.getRoleCode() == RoleCode.GD
                || team.index(companyId).values().stream().noneMatch(m -> m.getRoleCode() == RoleCode.GD && m.mayApprove()));
    }

    private C3View c3View(WorkflowProduct p, TeamMember me) {
        Map<C3Code, C3Item> list = c3(p);
        boolean member = me != null && me.isActive() && access.has("workflow:update") && p.c2Complete();
        boolean independent = member && p.getC3PreparedAt() != null && !me.getUserId().equals(p.getC3PreparedBy());
        boolean web = C3Code.complete(c -> status(list, c), false);
        boolean ads = C3Code.complete(c -> status(list, c), true);
        List<UUID> people = new ArrayList<>(Arrays.asList(p.getC3PreparedBy(), p.getWebApprovedBy(), p.getAdsApprovedBy(), p.getLaunchDecidedBy()));
        list.values().forEach(i -> people.add(i.getCheckedBy()));
        Map<UUID, String> names = team.names(p.getCompanyId(), people);
        return new C3View(Arrays.stream(C3Code.values()).map(c -> {
            C3Item i = list.get(c);
            return new C3ItemView(c.name(), c.department() == null ? null : c.department().name(), status(list, c).name(), i == null ? null : i.getEvidenceForm(),
                    i == null ? null : i.getEvidence(), i == null ? null : i.getNote(), i == null ? null : name(names, i.getCheckedBy()),
                    i == null ? null : i.getCheckedAt(), member && mayConfirm(c, me));
        }).toList(), web, ads, issues.openCritical(p.getId()), name(names, p.getC3PreparedBy()), p.getC3PreparedAt(), name(names, p.getWebApprovedBy()),
                p.getWebApprovedAt(), name(names, p.getAdsApprovedBy()), p.getAdsApprovedAt(),
                p.getLaunchDecision() == null ? null : p.getLaunchDecision().name(), p.getLaunchReason(), p.getLaunchReviewDate(),
                name(names, p.getLaunchDecidedBy()), p.getLaunchDecidedAt(), member && web && p.getC3PreparedAt() == null,
                independent && me.mayApprove() && web && p.getWebApprovedAt() == null,
                independent && me.mayApprove() && ads && p.getWebApprovedAt() != null && p.getAdsApprovedAt() == null,
                member && mayDecideLaunch(p.getCompanyId(), me));
    }

    // ----------------------------------------------------------------

    private void requireComplete(WorkflowProduct p) {
        List<String> missing = missing(items.findByProductIdOrderByItemNo(p.getId()),
                questions.findByProductIdInAndAnsweredAtIsNull(Set.of(p.getId())).size(), skuCount(p));
        if (!missing.isEmpty()) throw ErpException.unprocessable("C2_INCOMPLETE", "Still missing: " + String.join(", ", missing));
    }

    private static List<String> missing(List<C2Item> list, int openQuestions, int skus) {
        Stream<String> open = list.stream().filter(i -> i.getStatus() == C2Status.MISSING).map(i -> "C2-%02d".formatted(i.getItemNo()));
        return Stream.concat(open, Stream.concat(openQuestions > 0 ? Stream.of("OPEN_QUESTIONS") : Stream.empty(),
                skus == 0 ? Stream.of("NO_SKU") : Stream.empty())).toList();
    }

    private void checkLinks(UUID companyId, ProductCommand c) {
        if (c.erpProductId() != null && catalog.product(companyId, c.erpProductId()).isEmpty()) {
            throw ErpException.badRequest("INVALID_PRODUCT", "Unknown ERP product");
        }
        if (c.ownerUserId() != null && !team.index(companyId).containsKey(c.ownerUserId())) {
            throw ErpException.badRequest("ASSIGNEE_NOT_IN_TEAM", "The owner is not in the team");
        }
    }

    private int skuCount(WorkflowProduct p) {
        return p.getErpProductId() == null ? 0
                : catalog.product(p.getCompanyId(), p.getErpProductId()).map(ProductCatalog.ProductRef::skuCount).orElse(0);
    }

    private WorkflowProduct lock(UUID id) {
        return products.lock(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("workflow_product"));
    }

    private void record(String action, WorkflowProduct p, String summary, Map<String, Object> details) {
        audit.record("workflow_product." + action, "workflow_product", p.getId(), summary, details);
    }

    List<ProductRow> rows(UUID companyId, List<WorkflowProduct> list) {
        if (list.isEmpty()) return List.of();
        Set<UUID> ids = list.stream().map(WorkflowProduct::getId).collect(Collectors.toSet());
        Map<UUID, Long> ok = items.findByProductIdIn(ids).stream().filter(i -> i.getStatus() != C2Status.MISSING)
                .collect(Collectors.groupingBy(C2Item::getProductId, Collectors.counting()));
        Map<UUID, Long> live = c3Items.findByProductIdIn(ids).stream().filter(i -> i.getStatus() == C3Status.PASS || i.getStatus() == C3Status.NA)
                .collect(Collectors.groupingBy(C3Item::getProductId, Collectors.counting()));
        Map<UUID, Long> open = questions.findByProductIdInAndAnsweredAtIsNull(ids).stream()
                .collect(Collectors.groupingBy(Question::getProductId, Collectors.counting()));
        Map<UUID, List<WorkflowTask>> work = tasks.findByCompanyIdAndProductIdIn(companyId, ids).stream()
                .filter(t -> t.getStatus() != TaskStatus.CANCELLED).collect(Collectors.groupingBy(WorkflowTask::getProductId));
        Map<UUID, String> names = team.names(companyId, list.stream().map(WorkflowProduct::getOwnerUserId).toList());
        LocalDate today = team.today(companyId);
        return list.stream().map(p -> {
            List<WorkflowTask> ts = work.getOrDefault(p.getId(), List.of());
            return new ProductRow(p.getId(), p.getCode(), p.getName(), p.getOwnerUserId() == null ? null : names.get(p.getOwnerUserId()),
                    p.getTargetLaunch(), p.getC2Status().name(), ok.getOrDefault(p.getId(), 0L).intValue(), open.getOrDefault(p.getId(), 0L).intValue(),
                    p.stage(), ts.size(), (int) ts.stream().filter(t -> t.getStatus() == TaskStatus.DONE).count(),
                    (int) ts.stream().filter(t -> t.getStatus() == TaskStatus.BLOCKED).count(),
                    (int) ts.stream().filter(t -> t.getStatus() != TaskStatus.DONE && t.getDeadline().isBefore(today)).count(),
                    live.getOrDefault(p.getId(), 0L).intValue(), p.getLaunchDecision() == null ? null : p.getLaunchDecision().name());
        }).toList();
    }

    private ProductDetail detail(WorkflowProduct p) {
        UUID companyId = p.getCompanyId();
        List<C2Item> list = items.findByProductIdOrderByItemNo(p.getId());
        List<Question> qs = questions.findByProductIdOrderByAskedAtDesc(p.getId());
        List<UUID> people = new ArrayList<>(Arrays.asList(p.getC2SubmittedBy(), p.getC2ApprovedBy()));
        list.forEach(i -> people.add(i.getUpdatedBy()));
        qs.forEach(q -> people.addAll(Arrays.asList(q.getAskedBy(), q.getAnsweredBy())));
        Map<UUID, String> names = team.names(companyId, people);
        ProductCatalog.ProductRef erp = p.getErpProductId() == null ? null : catalog.product(companyId, p.getErpProductId()).orElse(null);
        var me = team.index(companyId).get(CurrentUser.id());
        boolean member = me != null && me.isActive() && access.has("workflow:update");
        boolean approver = member && me.mayApprove();
        boolean locked = p.c2Complete();
        int skus = erp == null ? 0 : erp.skuCount();
        List<String> missing = missing(list, (int) qs.stream().filter(Question::open).count(), skus);
        return new ProductDetail(rows(companyId, List.of(p)).getFirst(), p.getErpProductId(), erp == null ? null : erp.name(), skus,
                p.getOwnerUserId(), p.getNote(),
                list.stream().map(i -> new ItemView(i.getItemNo(), i.getStatus().name(), i.getNote(), name(names, i.getUpdatedBy()), i.getUpdatedAt(),
                        !locked && (MANAGEMENT_ITEMS.contains(i.getItemNo()) ? approver : member))).toList(),
                qs.stream().map(q -> new QuestionView(q.getId(), q.getQuestion(), q.getAskedTo(), name(names, q.getAskedBy()), q.getAskedAt(),
                        q.getAnswer(), name(names, q.getAnsweredBy()), q.getAnsweredAt())).toList(),
                missing, name(names, p.getC2SubmittedBy()), p.getC2SubmittedAt(), name(names, p.getC2ApprovedBy()), p.getC2ApprovedAt(),
                p.isWebEligible(), p.isAdsEligible(), c3View(p, me),
                taskService.views(companyId, tasks.findByCompanyIdAndProductIdOrderByNumberAsc(companyId, p.getId())),
                member && p.getC2Status() == C2Gate.PENDING && missing.isEmpty(),
                approver && p.getC2Status() == C2Gate.SUBMITTED && !CurrentUser.id().equals(p.getC2SubmittedBy()),
                approver && p.getC2Status() != C2Gate.PENDING, p.getVersion() == null ? 0 : p.getVersion());
    }

    private static String name(Map<UUID, String> names, UUID id) {
        return id == null ? null : names.get(id);
    }
}
