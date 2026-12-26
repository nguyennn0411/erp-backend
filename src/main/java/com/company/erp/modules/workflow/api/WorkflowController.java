package com.company.erp.modules.workflow.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.workflow.application.CoordinationService;
import com.company.erp.modules.workflow.application.ChangeService;
import com.company.erp.modules.workflow.application.HandoffService;
import com.company.erp.modules.workflow.application.IssueService;
import com.company.erp.modules.workflow.application.IssueService.IssueView;
import com.company.erp.modules.workflow.application.IssueService.NewIssue;
import com.company.erp.modules.workflow.application.TeamService;
import com.company.erp.modules.workflow.application.TeamService.TeamView;
import com.company.erp.modules.workflow.application.WorkflowProductService;
import com.company.erp.modules.workflow.application.WorkflowProductService.ProductCommand;
import com.company.erp.modules.workflow.application.WorkflowProductService.ProductDetail;
import com.company.erp.modules.workflow.application.WorkflowProductService.ProductRow;
import com.company.erp.modules.workflow.application.WorkflowTaskService;
import com.company.erp.modules.workflow.application.WorkflowTaskService.CheckCommand;
import com.company.erp.modules.workflow.application.WorkflowTaskService.QcLogView;
import com.company.erp.modules.workflow.application.WorkflowTaskService.Queue;
import com.company.erp.modules.workflow.application.WorkflowTaskService.SubmitCommand;
import com.company.erp.modules.workflow.application.WorkflowTaskService.TaskCommand;
import com.company.erp.modules.workflow.application.WorkflowTaskService.TaskDetail;
import com.company.erp.modules.workflow.application.WorkflowTaskService.TaskView;
import com.company.erp.modules.workflow.domain.BlockedKind;
import com.company.erp.modules.workflow.domain.C2Status;
import com.company.erp.modules.workflow.domain.C3Code;
import com.company.erp.modules.workflow.domain.C3Status;
import com.company.erp.modules.workflow.domain.Decision;
import com.company.erp.modules.workflow.domain.DetectedAt;
import com.company.erp.modules.workflow.domain.ErrorCode;
import com.company.erp.modules.workflow.domain.Escalation;
import com.company.erp.modules.workflow.domain.HandoffCode;
import com.company.erp.modules.workflow.domain.LaunchDecision;
import com.company.erp.modules.workflow.domain.Severity;
import com.company.erp.modules.workflow.domain.Change;
import com.company.erp.modules.workflow.domain.ChangeImpact;
import com.company.erp.modules.workflow.domain.ChangeKind;
import com.company.erp.modules.workflow.domain.Department;
import com.company.erp.modules.workflow.domain.RoleCode;
import com.company.erp.modules.workflow.domain.TaskStatus;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/workflow")
@Tag(name = "Operations workflow")
class WorkflowController {

    record MemberRequest(@NotNull RoleCode roleCode, @NotNull Department department, Boolean canReview, Boolean canApprove, Boolean active) {
    }

    record ProductRequest(@Size(max = 40) @Pattern(regexp = "[A-Za-z0-9_-]+") String code, @NotBlank @Size(max = 300) String name,
            UUID erpProductId, UUID ownerUserId, LocalDate targetLaunch, @Size(max = 2000) String note, Long version) {
        ProductCommand command() {
            return new ProductCommand(code, name, erpProductId, ownerUserId, targetLaunch, note, version);
        }
    }

    record NewProductRequest(@NotBlank @Size(max = 40) @Pattern(regexp = "[A-Za-z0-9_-]+") String code, @NotBlank @Size(max = 300) String name,
            UUID erpProductId, UUID ownerUserId, LocalDate targetLaunch, @Size(max = 2000) String note) {
    }

    record ItemRequest(@NotNull C2Status status, @Size(max = 1000) String note) {
    }

    record QuestionRequest(@NotBlank @Size(max = 1000) String question, @NotBlank @Size(max = 100) String askedTo) {
    }

    record AnswerRequest(@NotBlank @Size(max = 2000) String answer) {
    }

    record ReasonRequest(@NotBlank @Size(max = 1000) String reason) {
    }

    record C3ItemRequest(@NotNull C3Status status, @Size(max = 10) String evidenceForm, @Size(max = 1000) String evidence, @Size(max = 1000) String note) {
    }

    record LaunchRequest(@NotNull LaunchDecision decision, @Size(max = 1000) String reason, LocalDate reviewDate) {
    }

    record NewIssueRequest(@NotNull ErrorCode errorCode, @NotNull Severity severity, @NotBlank @Size(max = 2000) String description) {
    }

    record IssueRequest(@NotNull UUID taskId, @NotNull DetectedAt detectedAt, @NotNull ErrorCode errorCode, @NotNull Severity severity,
            @NotBlank @Size(max = 2000) String description, @Size(max = 300) String asset, UUID ownerId, LocalDate dueDate) {
    }

    record AssignRequest(@NotNull UUID ownerId, @NotNull LocalDate dueDate) {
    }

    record RepairRequest(@NotBlank @Size(max = 2000) String rootCause, @NotBlank @Size(max = 2000) String repairAction) {
    }

    record RecheckRequest(@NotNull Boolean passed, @Size(max = 1000) String note) {
    }

    record EscalateRequest(@NotNull Escalation level, @NotBlank @Size(max = 1000) String reason) {
    }

    record PartyRequest(@NotNull Department department, @NotNull ChangeImpact impact, @NotBlank @Size(max = 1000) String note, UUID assigneeId, LocalDate deadline) {
    }

    record ChangeRequest(@NotNull Department sourceDepartment, @NotNull ChangeKind kind, @NotBlank @Size(max = 1000) String description,
            @NotBlank @Size(max = 500) String oldValue, @NotBlank @Size(max = 500) String newValue, @NotNull LocalDate effectiveDate,
            @NotBlank @Size(max = 50) String versionRef, @Size(max = 1000) String link, boolean liveImpact, @NotNull @Size(min = 1, max = 7) List<@NotNull @Valid PartyRequest> parties) {
    }

    record HandoffRequest(@NotNull HandoffCode code, @NotNull Department toDepartment, @NotNull UUID receiverId, @Size(max = 1000) String link,
            @NotBlank @Size(max = 300) String quantity, @NotBlank @Size(max = 1000) String limitations, LocalDate dueDate, Boolean packageComplete) {
    }

    record ReceiptRequest(@NotNull Boolean accept, Set<Integer> passedChecks, @Min(0) @Max(999) Integer minor, @Size(max = 2000) String comments,
            @Size(max = 20) List<@Valid NewIssueRequest> issues) {
    }

    record TaskRequest(Department department, UUID productId, @NotBlank @Size(max = 300) String name, @NotBlank @Size(max = 100) String sopRef,
            @NotBlank String taskType, @Pattern(regexp = "P[1-4]") String priority, @NotNull UUID assigneeId, @NotNull UUID reviewerId,
            UUID approverId, @NotNull LocalDate startDate, @NotNull LocalDate deadline, UUID dependsOnId, @Size(max = 2000) String notes,
            Long version) {
        TaskCommand command() {
            return new TaskCommand(department, productId, name, sopRef, taskType, priority, assigneeId, reviewerId, approverId, startDate, deadline,
                    dependsOnId, notes, version);
        }
    }

    record SubmitRequest(@Size(max = 1000) String outputLink, @Size(max = 20) String outputVersion, @Size(max = 200) String checklist,
            @Min(0) @Max(999) Integer critical, @Min(0) @Max(999) Integer major, @Min(0) @Max(999) Integer minor, @Size(max = 2000) String comments) {
    }

    record BlockRequest(@NotNull BlockedKind kind, @Size(max = 1000) String reason, UUID dependsOnId) {
    }

    record CheckRequest(@Min(0) @Max(999) Integer minor, Decision decision, @Size(max = 200) String checklist, @Size(max = 1000) String comments,
            @Size(max = 1000) String evidence, @Size(max = 20) List<@Valid NewIssueRequest> issues) {
        CheckCommand command() {
            return new CheckCommand(zero(minor), decision, checklist, comments, evidence, found(issues));
        }
    }

    private static List<NewIssue> found(List<NewIssueRequest> list) {
        return list == null ? List.of() : list.stream().map(i -> new NewIssue(i.errorCode(), i.severity(), i.description())).toList();
    }

    private static int zero(Integer i) {
        return i == null ? 0 : i;
    }

    private final TeamService team;
    private final WorkflowProductService products;
    private final WorkflowTaskService tasks;
    private final HandoffService handoffs;
    private final ChangeService changes;
    private final IssueService issues;
    private final CoordinationService coordination;

    WorkflowController(TeamService team, WorkflowProductService products, WorkflowTaskService tasks, HandoffService handoffs, ChangeService changes, IssueService issues,
            CoordinationService coordination) {
        this.team = team;
        this.products = products;
        this.tasks = tasks;
        this.handoffs = handoffs;
        this.changes = changes;
        this.issues = issues;
        this.coordination = coordination;
    }

    @GetMapping("/overview")
    CoordinationService.Overview overview() {
        return coordination.overview();
    }

    @GetMapping("/team")
    TeamView team() {
        return team.view();
    }

    @PutMapping("/team/{userId}")
    TeamView putMember(@PathVariable UUID userId, @Valid @RequestBody MemberRequest r) {
        return team.put(userId, new TeamService.MemberCommand(r.roleCode(), r.department(), Boolean.TRUE.equals(r.canReview()),
                Boolean.TRUE.equals(r.canApprove()), r.active() == null || r.active()));
    }

    // ---------------------------------------------------------------- products & C2

    @GetMapping("/products")
    List<ProductRow> products() {
        return products.list();
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    ProductDetail createProduct(@Valid @RequestBody NewProductRequest r) {
        return products.create(new ProductCommand(r.code(), r.name(), r.erpProductId(), r.ownerUserId(), r.targetLaunch(), r.note(), null));
    }

    @GetMapping("/products/{id}")
    ProductDetail product(@PathVariable UUID id) {
        return products.get(id);
    }

    @PutMapping("/products/{id}")
    ProductDetail updateProduct(@PathVariable UUID id, @Valid @RequestBody ProductRequest r) {
        return products.update(id, r.command());
    }

    @PutMapping("/products/{id}/c2/{itemNo}")
    ProductDetail setItem(@PathVariable UUID id, @PathVariable int itemNo, @Valid @RequestBody ItemRequest r) {
        return products.setItem(id, itemNo, r.status(), r.note());
    }

    @PostMapping("/products/{id}/questions")
    ProductDetail ask(@PathVariable UUID id, @Valid @RequestBody QuestionRequest r) {
        return products.ask(id, r.question(), r.askedTo());
    }

    @PostMapping("/questions/{id}/answer")
    ProductDetail answer(@PathVariable UUID id, @Valid @RequestBody AnswerRequest r) {
        return products.answer(id, r.answer());
    }

    @PostMapping("/products/{id}/c2/submit")
    ProductDetail submitC2(@PathVariable UUID id) {
        return products.submitC2(id);
    }

    @PostMapping("/products/{id}/c2/approve")
    ProductDetail approveC2(@PathVariable UUID id) {
        return products.approveC2(id);
    }

    @PostMapping("/products/{id}/c2/reopen")
    ProductDetail reopenC2(@PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        return products.reopenC2(id, r.reason());
    }

    @PutMapping("/products/{id}/c3/{item}")
    ProductDetail setC3Item(@PathVariable UUID id, @PathVariable C3Code item, @Valid @RequestBody C3ItemRequest r) {
        return products.setC3Item(id, item, r.status(), r.evidenceForm(), r.evidence(), r.note());
    }

    @PostMapping("/products/{id}/c3/submit")
    ProductDetail submitC3(@PathVariable UUID id) {
        return products.submitC3(id);
    }

    @PostMapping("/products/{id}/c3/approve-web")
    ProductDetail approveWeb(@PathVariable UUID id) {
        return products.approveC3(id, false);
    }

    @PostMapping("/products/{id}/c3/approve-ads")
    ProductDetail approveAds(@PathVariable UUID id) {
        return products.approveC3(id, true);
    }

    @PostMapping("/products/{id}/launch")
    ProductDetail launch(@PathVariable UUID id, @Valid @RequestBody LaunchRequest r) {
        return products.decideLaunch(id, r.decision(), r.reason(), r.reviewDate());
    }

    // ---------------------------------------------------------------- tasks

    @GetMapping("/tasks")
    List<TaskView> board(@RequestParam(required = false) TaskStatus status, @RequestParam(required = false) Department department,
            @RequestParam(required = false) UUID productId, @RequestParam(required = false) UUID personId,
            @RequestParam(defaultValue = "false") boolean overdue, @RequestParam(required = false) String q) {
        return tasks.board(status, department, productId, personId, overdue, q);
    }

    @PostMapping("/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    TaskDetail createTask(@Valid @RequestBody TaskRequest r) {
        return tasks.create(r.command());
    }

    @GetMapping("/tasks/{id}")
    TaskDetail task(@PathVariable UUID id) {
        return tasks.get(id);
    }

    @PutMapping("/tasks/{id}")
    TaskDetail updateTask(@PathVariable UUID id, @Valid @RequestBody TaskRequest r) {
        return tasks.update(id, r.command());
    }

    @PostMapping("/tasks/{id}/start")
    TaskDetail start(@PathVariable UUID id) {
        return tasks.start(id);
    }

    @PostMapping("/tasks/{id}/submit")
    TaskDetail submit(@PathVariable UUID id, @Valid @RequestBody SubmitRequest r) {
        return tasks.submit(id, new SubmitCommand(r.outputLink(), r.outputVersion(), r.checklist(), zero(r.critical()), zero(r.major()),
                zero(r.minor()), r.comments()));
    }

    @PostMapping("/tasks/{id}/block")
    TaskDetail block(@PathVariable UUID id, @Valid @RequestBody BlockRequest r) {
        return tasks.block(id, r.kind(), r.reason(), r.dependsOnId());
    }

    @PostMapping("/tasks/{id}/unblock")
    TaskDetail unblock(@PathVariable UUID id) {
        return tasks.unblock(id);
    }

    @PostMapping("/tasks/{id}/cancel")
    TaskDetail cancel(@PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        return tasks.cancel(id, r.reason());
    }

    @PostMapping("/tasks/{id}/qc")
    TaskDetail review(@PathVariable UUID id, @Valid @RequestBody CheckRequest r) {
        return tasks.review(id, r.command());
    }

    @PostMapping("/tasks/{id}/decision")
    TaskDetail decide(@PathVariable UUID id, @Valid @RequestBody CheckRequest r) {
        return tasks.decide(id, r.command());
    }

    @PostMapping("/tasks/{id}/receive")
    TaskDetail receive(@PathVariable UUID id, @Valid @RequestBody CheckRequest r) {
        return tasks.receive(id, r.command());
    }

    // ---------------------------------------------------------------- hand-offs between departments

    @GetMapping("/handoffs")
    List<HandoffService.HandoffView> handoffs(@RequestParam(defaultValue = "false") boolean history, @RequestParam(defaultValue = "false") boolean mine,
            @RequestParam(required = false) UUID taskId) {
        return handoffs.list(history, mine, taskId);
    }

    @PostMapping("/tasks/{id}/handoffs")
    @ResponseStatus(HttpStatus.CREATED)
    HandoffService.HandoffView handOver(@PathVariable UUID id, @Valid @RequestBody HandoffRequest r) {
        return handoffs.send(id, new HandoffService.SendCommand(r.code(), r.toDepartment(), r.receiverId(), r.link(), r.quantity(), r.limitations(),
                r.dueDate(), Boolean.TRUE.equals(r.packageComplete())));
    }

    @PostMapping("/handoffs/{id}/receipt")
    HandoffService.HandoffView receipt(@PathVariable UUID id, @Valid @RequestBody ReceiptRequest r) {
        return handoffs.decide(id, r.accept(), r.passedChecks(), new CheckCommand(zero(r.minor()), null, null, r.comments(), null, found(r.issues())));
    }

    @PostMapping("/handoffs/{id}/withdraw")
    HandoffService.HandoffView withdraw(@PathVariable UUID id) {
        return handoffs.withdraw(id);
    }

    // ---------------------------------------------------------------- changes after a hand-off

    @GetMapping("/changes")
    List<ChangeService.ChangeView> changes(@RequestParam(required = false) UUID productId) {
        return changes.list(productId);
    }

    @GetMapping("/products/{id}/users")
    List<ChangeService.User> users(@PathVariable UUID id, @RequestParam Department source) {
        return changes.users(id, source);
    }

    @PostMapping("/products/{id}/changes")
    @ResponseStatus(HttpStatus.CREATED)
    ChangeService.ChangeView propose(@PathVariable UUID id, @Valid @RequestBody ChangeRequest r) {
        return changes.propose(id, r.sourceDepartment(), new Change.Content(r.kind(), r.description(), r.oldValue(), r.newValue(), r.effectiveDate(), r.versionRef(), r.link(),
                r.liveImpact()), r.parties().stream().map(p -> new ChangeService.PartyCommand(p.department(), p.impact(), p.note(), p.assigneeId(), p.deadline())).toList());
    }

    @PostMapping("/changes/{id}/approve")
    ChangeService.ChangeView approveChange(@PathVariable UUID id) {
        return changes.approve(id);
    }

    @PostMapping("/changes/{id}/reject")
    ChangeService.ChangeView rejectChange(@PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        return changes.reject(id, r.reason());
    }

    @PostMapping("/changes/{id}/withdraw")
    ChangeService.ChangeView withdrawChange(@PathVariable UUID id) {
        return changes.withdraw(id);
    }

    // ---------------------------------------------------------------- issues

    @GetMapping("/issues")
    List<IssueView> issues(@RequestParam(defaultValue = "false") boolean closed, @RequestParam(required = false) UUID taskId,
            @RequestParam(defaultValue = "false") boolean mine) {
        return issues.list(closed, taskId, mine);
    }

    @PostMapping("/issues")
    @ResponseStatus(HttpStatus.CREATED)
    IssueView createIssue(@Valid @RequestBody IssueRequest r) {
        return issues.create(new IssueService.IssueCommand(r.taskId(), r.detectedAt(), r.errorCode(), r.severity(), r.description(), r.asset(), r.ownerId(), r.dueDate()));
    }

    @PutMapping("/issues/{id}/owner")
    IssueView assignIssue(@PathVariable UUID id, @Valid @RequestBody AssignRequest r) {
        return issues.assign(id, r.ownerId(), r.dueDate());
    }

    @PostMapping("/issues/{id}/start")
    IssueView startIssue(@PathVariable UUID id) {
        return issues.start(id);
    }

    @PostMapping("/issues/{id}/repaired")
    IssueView repaired(@PathVariable UUID id, @Valid @RequestBody RepairRequest r) {
        return issues.repaired(id, r.rootCause(), r.repairAction());
    }

    @PostMapping("/issues/{id}/recheck")
    IssueView recheck(@PathVariable UUID id, @Valid @RequestBody RecheckRequest r) {
        return issues.recheck(id, r.passed(), r.note());
    }

    @PostMapping("/issues/{id}/escalate")
    IssueView escalate(@PathVariable UUID id, @Valid @RequestBody EscalateRequest r) {
        return issues.escalate(id, r.level(), r.reason());
    }

    @PostMapping("/issues/{id}/wont-fix")
    IssueView wontFix(@PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        return issues.wontFix(id, r.reason());
    }

    @GetMapping("/queue")
    Queue queue(@RequestParam(defaultValue = "false") boolean all) {
        return tasks.queue(all);
    }

    @GetMapping("/qc-logs")
    PageResponse<QcLogView> qcLogs(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return tasks.qcLogs(PageQuery.of(page, size, null, java.util.Map.of(), Sort.by(Sort.Direction.DESC, "createdAt")));
    }
}
