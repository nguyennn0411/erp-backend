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
import com.company.erp.modules.workflow.domain.Question;
import com.company.erp.modules.workflow.domain.TaskStatus;
import com.company.erp.modules.workflow.domain.WorkflowProduct;
import com.company.erp.modules.workflow.domain.WorkflowTask;
import com.company.erp.modules.workflow.repository.C2ItemRepository;
import com.company.erp.modules.workflow.repository.QuestionRepository;
import com.company.erp.modules.workflow.repository.WorkflowProductRepository;
import com.company.erp.modules.workflow.repository.WorkflowTaskRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

/**
 * Products of the operations pipeline and their C2 hand-off gate (F01 tab 06): complete only with all 13 items, at least one
 * real SKU, no open question, and the approval of someone other than the person who submitted it.
 */
@Service
public class WorkflowProductService {

    static final int ITEMS = 13;
    private static final int SKU_ITEM = 3;
    /** C2-09 selling price and C2-13 go-ahead belong to management. */
    private static final Set<Integer> MANAGEMENT_ITEMS = Set.of(9, 13);

    public record ProductCommand(String code, String name, UUID erpProductId, UUID ownerUserId, LocalDate targetLaunch, String note, Long version) {
    }

    public record ProductRow(UUID id, String code, String name, String ownerName, LocalDate targetLaunch, String c2Status, int c2Ok,
            int openQuestions, String stage, int tasks, int done, int blocked, int overdue) {
    }

    public record ItemView(int itemNo, String status, String note, String updatedByName, Instant updatedAt, boolean editable) {
    }

    public record QuestionView(UUID id, String question, String askedTo, String askedByName, Instant askedAt, String answer,
            String answeredByName, Instant answeredAt) {
    }

    /** {@code missing}: codes of what still keeps C2 from being submitted. */
    public record ProductDetail(ProductRow product, UUID erpProductId, String erpProductName, int skuCount, UUID ownerUserId, String note,
            List<ItemView> items, List<QuestionView> questions, List<String> missing, String submittedByName, Instant submittedAt,
            String approvedByName, Instant approvedAt, boolean webEligible, boolean adsEligible, String c3Evidence, List<TaskView> tasks,
            boolean canSubmit, boolean canApprove, boolean canReopen, boolean canGoLive, long version) {
    }

    private final WorkflowProductRepository products;
    private final C2ItemRepository items;
    private final QuestionRepository questions;
    private final WorkflowTaskRepository tasks;
    private final WorkflowTaskService taskService;
    private final TeamService team;
    private final ProductCatalog catalog;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;

    public WorkflowProductService(WorkflowProductRepository products, C2ItemRepository items, QuestionRepository questions,
            WorkflowTaskRepository tasks, WorkflowTaskService taskService, TeamService team, ProductCatalog catalog, AccessControl access,
            AuditPublisher audit, Clock clock) {
        this.products = products;
        this.items = items;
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
        UUID companyId = access.requireCompanyId();
        if (products.codeTaken(companyId, c.code().trim())) throw ErpException.conflict("PRODUCT_CODE_TAKEN", "Product ID already exists");
        checkLinks(companyId, c);
        WorkflowProduct p = new WorkflowProduct(companyId, c.code(), c.name());
        p.edit(c.name(), c.erpProductId(), c.ownerUserId(), c.targetLaunch(), c.note());
        products.saveAndFlush(p);
        Instant now = clock.instant();
        for (int i = 1; i <= ITEMS; i++) items.save(new C2Item(companyId, p.getId(), i, now));
        items.flush();
        record("created", p, "Created product " + p.getCode(), Map.of());
        return detail(p);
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
        taskService.onC2Complete(p);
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
        p.reopenC2();
        products.saveAndFlush(p);
        record("c2_reopened", p, (wasComplete ? "Reopened" : "Rejected") + " C2 of " + p.getCode(), Map.of("reason", reason.trim()));
        if (wasComplete) taskService.onC2Reopened(p);
        return detail(p);
    }

    /** Interim Go-Live confirmation (the result of the F27 C3 check) until that check has its own screen. */
    @Transactional
    public ProductDetail goLive(UUID id, boolean web, boolean ads, String evidence) {
        access.require("workflow:update");
        WorkflowProduct p = lock(id);
        team.requireApprover(p.getCompanyId());
        p.goLive(web, ads, evidence);
        products.saveAndFlush(p);
        record("go_live_set", p, "Go-Live of " + p.getCode(), Map.of("web", web, "ads", ads));
        return detail(p);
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

    private List<ProductRow> rows(UUID companyId, List<WorkflowProduct> list) {
        if (list.isEmpty()) return List.of();
        Set<UUID> ids = list.stream().map(WorkflowProduct::getId).collect(Collectors.toSet());
        Map<UUID, Long> ok = items.findByProductIdIn(ids).stream().filter(i -> i.getStatus() != C2Status.MISSING)
                .collect(Collectors.groupingBy(C2Item::getProductId, Collectors.counting()));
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
                    (int) ts.stream().filter(t -> t.getStatus() != TaskStatus.DONE && t.getDeadline().isBefore(today)).count());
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
                p.isWebEligible(), p.isAdsEligible(), p.getC3Evidence(),
                taskService.views(companyId, tasks.findByCompanyIdAndProductIdOrderByNumberAsc(companyId, p.getId())),
                member && p.getC2Status() == C2Gate.PENDING && missing.isEmpty(),
                approver && p.getC2Status() == C2Gate.SUBMITTED && !CurrentUser.id().equals(p.getC2SubmittedBy()),
                approver && p.getC2Status() != C2Gate.PENDING, approver && locked, p.getVersion() == null ? 0 : p.getVersion());
    }

    private static String name(Map<UUID, String> names, UUID id) {
        return id == null ? null : names.get(id);
    }
}
