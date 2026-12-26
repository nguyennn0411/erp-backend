package com.company.erp.modules.workflow.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.company.erp.modules.products.ProductCatalog;
import com.company.erp.modules.workflow.application.ExcelFile.Line;
import com.company.erp.modules.workflow.application.WorkflowProductService.ProductCommand;
import com.company.erp.modules.workflow.application.WorkflowTaskService.TaskCommand;
import com.company.erp.modules.workflow.domain.BlockedKind;
import com.company.erp.modules.workflow.domain.Department;
import com.company.erp.modules.workflow.domain.Question;
import com.company.erp.modules.workflow.domain.TaskStatus;
import com.company.erp.modules.workflow.domain.TeamMember;
import com.company.erp.modules.workflow.domain.WorkflowProduct;
import com.company.erp.modules.workflow.domain.WorkflowTask;
import com.company.erp.modules.workflow.repository.QuestionRepository;
import com.company.erp.modules.workflow.repository.WorkflowProductRepository;
import com.company.erp.modules.workflow.repository.WorkflowTaskRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

/**
 * Takes over open work from the company's spreadsheets: F01 (products and their questions) and F26 (tasks), versions 1.0 and 1.1.
 * A preview does the real import and rolls it back, so it shows exactly what will happen. Existing records are never changed, and
 * QC results or approvals noted in a spreadsheet do not count as ones given in the ERP.
 */
@Service
public class ImportService {

    private static final String PRODUCTS = "01_PRODUCT";
    private static final String VARIANTS = "02_VARIANTS";
    private static final String QUESTIONS = "05_CLARIFICATION_LOG";
    private static final List<String> TASKS = List.of("01_MASTER_TASKS", "01_TASKS");
    /** F01 tabs whose content has no place in the ERP or has to be confirmed there. */
    private static final List<String> LEFT_OUT = List.of("03_CLAIMS", "04_FBV", "06_C2_HANDOFF");
    private static final int REF = 60;

    private static final Set<String> FINISHED = Set.of("COMPLETED", "DONE", "CANCELLED");
    private static final Set<String> WAITING = Set.of("BACKLOG", "READY", "TODO");
    private static final Set<String> RUNNING = Set.of("IN_PROGRESS", "SELF_QC");
    /** Checked, returned or approved outside the ERP: the work continues here and has to pass QC here. */
    private static final Set<String> CHECKED = Set.of("IN_REVIEW", "QC_PENDING", "REVISION_REQUIRED", "REVISION", "APPROVED", "HANDED_OFF");
    private static final Set<String> STOPPED = Set.of("BLOCKED", "ON_HOLD");

    public enum Result {
        CREATE, SKIP, ERROR
    }

    /** The client has the text of the code; {@code detail} is the column, name or value it is about. */
    public record Message(String code, String detail) {
    }

    /** {@code status}: the status the task gets in the ERP. */
    public record RowView(String sheet, int row, String type, String ref, String title, Result result, String status, List<Message> messages) {
    }

    /** Name used in the file and the team member who stands for it. */
    public record Person(String name, int rows, UUID userId) {
    }

    public record LeftOut(String sheet, int rows) {
    }

    public record Report(String form, String fingerprint, long created, long skipped, long failed, List<RowView> rows, List<Person> people,
            List<LeftOut> notImported) {
    }

    private final WorkflowProductService productService;
    private final WorkflowTaskService taskService;
    private final WorkflowProductRepository products;
    private final WorkflowTaskRepository tasks;
    private final QuestionRepository questions;
    private final ProductCatalog catalog;
    private final TeamService team;
    private final WorkflowNotifier notify;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public ImportService(WorkflowProductService productService, WorkflowTaskService taskService, WorkflowProductRepository products,
            WorkflowTaskRepository tasks, QuestionRepository questions, ProductCatalog catalog, TeamService team, WorkflowNotifier notify,
            AccessControl access, AuditPublisher audit, Clock clock, PlatformTransactionManager transactions) {
        this.productService = productService;
        this.taskService = taskService;
        this.products = products;
        this.tasks = tasks;
        this.questions = questions;
        this.catalog = catalog;
        this.team = team;
        this.notify = notify;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
    }

    /** What an import would do. {@code people}: team member per name in the file; null means nobody. */
    public Report preview(byte[] file, Map<String, UUID> people) {
        return run(file, people, null);
    }

    /** Imports what the preview with this fingerprint showed, or nothing when the outcome would differ by now. */
    public Report commit(byte[] file, Map<String, UUID> people, String fingerprint) {
        if (fingerprint == null || fingerprint.isBlank()) throw ErpException.badRequest("IMPORT_CHANGED", "Preview the file first");
        return run(file, people, fingerprint);
    }

    private Report run(byte[] file, Map<String, UUID> people, String confirmed) {
        access.require("workflow:manage");
        UUID companyId = access.requireCompanyId();
        ExcelFile book = ExcelFile.read(file);
        return tx.execute(status -> {
            Run run = new Run(companyId, people);
            String form = run.read(book);
            Report report = run.report(form, file);
            if (confirmed == null) {
                status.setRollbackOnly();
                return report;
            }
            if (!confirmed.equals(report.fingerprint())) {
                throw ErpException.conflict("IMPORT_CHANGED", "The data changed since the preview; preview the file again");
            }
            if (report.created() == 0) throw ErpException.unprocessable("IMPORT_NOTHING", "There is nothing to import");
            run.assigned.forEach((user, count) -> notify.imported(companyId, user, count));
            audit.record("workflow.imported", "workflow_import", null, "Imported " + report.created() + " rows from " + form,
                    Map.of("form", form, "created", report.created(), "skipped", report.skipped(), "failed", report.failed()));
            return report;
        });
    }

    /** One row on its way into the ERP. */
    private static final class Item {
        final String sheet;
        final Line line;
        final String type;
        final String ref;
        final String title;
        final List<Message> messages = new ArrayList<>();
        Result result;
        String status;
        UUID id;
        boolean finished;

        Item(String sheet, Line line, String type, String ref, String title) {
            this.sheet = sheet;
            this.line = line;
            this.type = type;
            this.ref = ref;
            this.title = title;
        }

        void note(String code, String detail) {
            messages.add(new Message(code, detail));
        }

        void fail(String code, String detail) {
            result = Result.ERROR;
            note(code, detail);
        }

        void skip(String code, String detail) {
            result = Result.SKIP;
            note(code, detail);
        }

        /** A required value of at most {@code max} characters, or null after noting the error. */
        String need(String column, String value, int max) {
            if (value == null) fail("MISSING_FIELD", column);
            else if (value.length() > max) fail("TOO_LONG", column + " (" + max + ")");
            return value;
        }

        LocalDate needDate(String column, String value) {
            if (need(column, value, 40) == null) return null;
            LocalDate d = ExcelFile.date(value);
            if (d == null) fail("INVALID_VALUE", column + ": " + value);
            return d;
        }

        boolean open() {
            return result == null;
        }
    }

    private final class Run {

        private final UUID companyId;
        private final Map<String, UUID> chosen = new HashMap<>();
        private final Map<String, UUID> members = new HashMap<>();
        private final Map<String, Person> people = new LinkedHashMap<>();
        private final Map<String, WorkflowProduct> byCode = new HashMap<>();
        private final List<Item> items = new ArrayList<>();
        private final List<LeftOut> leftOut = new ArrayList<>();
        private final Map<UUID, Integer> assigned = new LinkedHashMap<>();

        Run(UUID companyId, Map<String, UUID> people) {
            this.companyId = companyId;
            people.forEach((name, user) -> chosen.put(upper(name), user));
            List<UUID> active = team.index(companyId).values().stream().filter(TeamMember::isActive).map(TeamMember::getUserId).toList();
            Set<String> twice = new HashSet<>();
            team.names(companyId, active).forEach((id, name) -> {
                if (members.put(upper(name), id) != null) twice.add(upper(name));
            });
            twice.forEach(members::remove);
            products.findByCompanyIdOrderByCodeAsc(companyId).forEach(p -> byCode.put(upper(p.getCode()), p));
        }

        String read(ExcelFile book) {
            String taskTab = TASKS.stream().filter(book::has).findFirst().orElse(null);
            if (taskTab != null) {
                tasks(book, taskTab);
                return "F26";
            }
            if (!book.has(PRODUCTS)) throw ErpException.badRequest("IMPORT_UNKNOWN_FORM", "The file is neither F01 nor F26");
            products(book);
            questions(book);
            for (String tab : LEFT_OUT) {
                long rows = book.tab(tab).stream().filter(l -> l.get("Product ID") != null || l.get("Claim ID") != null).count();
                if (rows > 0) leftOut.add(new LeftOut(tab, (int) rows));
            }
            return "F01";
        }

        /** Adds the row; null when it has no content or is one of the forms' own examples. */
        private Item item(String sheet, Line line, String type, String ref, String title) {
            if (ref == null && title == null) return null;
            Item i = new Item(sheet, line, type, ref == null ? null : upper(ref), title);
            items.add(i);
            if (upper(title).startsWith("SAMPLE") || upper(ref).startsWith("SAMPLE")) i.skip("SAMPLE", null);
            return i.open() ? i : null;
        }

        private static List<Item> withoutDuplicates(List<Item> list) {
            Map<String, Long> count = list.stream().filter(i -> i.ref != null).collect(Collectors.groupingBy(i -> i.ref, Collectors.counting()));
            for (Item i : list) if (i.ref != null && count.get(i.ref) > 1) i.fail("DUPLICATE_ID", i.ref);
            return list.stream().filter(Item::open).toList();
        }

        // ------------------------------------------------------------ F01

        private void products(ExcelFile book) {
            List<Item> list = new ArrayList<>();
            for (Line l : book.tab(PRODUCTS)) {
                Item i = item(PRODUCTS, l, "PRODUCT", l.get("Product ID"), l.get("Product Name"));
                if (i != null) list.add(i);
            }
            Map<String, Set<String>> skus = new HashMap<>();
            for (Line l : book.tab(VARIANTS)) {
                if (l.get("SKU") != null && l.get("Product ID") != null) {
                    skus.computeIfAbsent(upper(l.get("Product ID")), k -> new HashSet<>()).add(l.get("SKU"));
                }
            }
            for (Item i : withoutDuplicates(list)) product(i, skus.getOrDefault(i.ref, Set.of()));
        }

        private void product(Item i, Set<String> skus) {
            Line l = i.line;
            String code = i.need("Product ID", l.get("Product ID"), 40);
            i.need("Product Name", i.title, 300);
            if (code != null && !code.matches("[A-Za-z0-9_-]+")) i.fail("INVALID_VALUE", "Product ID: " + code);
            if (!i.open()) return;
            if (byCode.containsKey(i.ref)) {
                i.skip("ALREADY_EXISTS", null);
                return;
            }
            String ownerName = l.get("R&D Owner");
            UUID owner = ownerName == null ? null : person(ownerName);
            if (ownerName != null && owner == null) i.note("OWNER_NOT_MAPPED", ownerName);
            List<String> missing = new ArrayList<>();
            for (String column : List.of("Product Type", "Approved Version", "Target Customer", "Price Min", "Price Max", "Real Photos Link", "R&D Owner")) {
                if (l.get(column) == null) missing.add(column);
            }
            if (!missing.isEmpty()) i.note("INCOMPLETE", String.join(", ", missing));
            String note = notes(l, "Product Type", "Design / Fabric ID", "Category / Niche", "Target Customer", "Approved Version", "Price Min", "Price Max",
                    "Real Photos Link", "Gate Passed", "Received By", "Source / Notes");
            if (note.length() > 2000) {
                i.fail("TOO_LONG", "Source / Notes");
                return;
            }
            UUID erpProduct = erpProduct(i, skus);
            create(i, () -> {
                WorkflowProduct p = productService.add(companyId, new ProductCommand(code, i.title, erpProduct, owner, null, note, null));
                byCode.put(i.ref, p);
            });
        }

        /** The ERP product (normally synchronised from the shop) that has the SKUs; nothing is made up when there is none. */
        private UUID erpProduct(Item i, Set<String> skus) {
            if (skus.isEmpty()) return null;
            Map<String, UUID> found = catalog.productIdsBySku(companyId, skus);
            Set<UUID> owners = new HashSet<>(found.values());
            String count = found.size() + "/" + skus.size();
            i.note(owners.isEmpty() ? "SKU_NOT_FOUND" : owners.size() == 1 ? "SKU_LINKED" : "SKU_AMBIGUOUS", count);
            return owners.size() == 1 ? owners.iterator().next() : null;
        }

        private void questions(ExcelFile book) {
            List<Item> list = new ArrayList<>();
            for (Line l : book.tab(QUESTIONS)) {
                Item i = item(QUESTIONS, l, "QUESTION", l.get("Q ID"), l.get("Question"));
                if (i != null) list.add(i);
            }
            Map<UUID, Set<String>> known = new HashMap<>();
            for (Item i : withoutDuplicates(list)) question(i, known);
        }

        private void question(Item i, Map<UUID, Set<String>> known) {
            Line l = i.line;
            if (upper(l.get("Product ID")).startsWith("SAMPLE")) {
                i.skip("SAMPLE", null);
                return;
            }
            i.need("Q ID", i.ref, REF);
            i.need("Question", i.title, 1000);
            String askedTo = i.need("Asked To", l.get("Asked To"), 100);
            String code = i.need("Product ID", l.get("Product ID"), 40);
            LocalDate asked = i.needDate("Asked Date", l.get("Asked Date"));
            String status = upper(i.need("Status", l.get("Status"), 40));
            String answer = l.get("Answer");
            boolean open = status.equals("OPEN");
            if (!open && !status.isEmpty() && !status.equals("ANSWERED") && !status.equals("CLOSED")) i.fail("INVALID_VALUE", "Status: " + status);
            else if (!open && !status.isEmpty()) i.need("Answer", answer, 2000);
            WorkflowProduct p = code == null ? null : byCode.get(upper(code));
            if (code != null && p == null) i.fail("UNKNOWN_PRODUCT", code);
            String text = i.title + (l.get("Impact") == null ? "" : "\nẢnh hưởng: " + l.get("Impact")) + (open && answer != null ? "\nTrả lời tạm: " + answer : "");
            if (i.open() && text.length() > 1000) i.fail("TOO_LONG", "Question (1000)");
            if (!i.open()) return;
            Set<String> refs = known.computeIfAbsent(p.getId(), id -> questions.findByProductIdOrderByAskedAtDesc(id).stream().map(Question::getExternalRef)
                    .collect(Collectors.toSet()));
            if (refs.contains(i.ref)) {
                i.skip("ALREADY_EXISTS", null);
                return;
            }
            create(i, () -> {
                p.c2Edited();
                products.save(p);
                Instant now = clock.instant();
                Question q = new Question(companyId, p.getId(), text, askedTo, CurrentUser.id(), asked.atStartOfDay(ZoneOffset.UTC).toInstant());
                q.importedAs(i.ref);
                if (!open) q.answer(answer, CurrentUser.id(), now);
                questions.saveAndFlush(q);
            });
            i.status = open ? "OPEN" : "ANSWERED";
        }

        // ------------------------------------------------------------ F26

        private void tasks(ExcelFile book, String tab) {
            List<Item> list = new ArrayList<>();
            for (Line l : book.tab(tab)) {
                Item i = item(tab, l, "TASK", l.get("Task ID"), l.get("Task Title", "Task Name"));
                if (i != null) list.add(i);
            }
            withoutDuplicates(list);
            Map<String, Item> inFile = new HashMap<>();
            for (Item i : list) if (i.ref != null) inFile.putIfAbsent(i.ref, i);
            Set<String> refs = new HashSet<>(inFile.keySet());
            for (Item i : list) if (i.line.get("Dependency") != null) refs.add(upper(i.line.get("Dependency")));
            Map<String, UUID> existing = tasks.findByCompanyIdAndExternalRefIn(companyId, refs).stream()
                    .collect(Collectors.toMap(WorkflowTask::getExternalRef, WorkflowTask::getId, (a, b) -> a, HashMap::new));

            List<Item> waiting = new ArrayList<>();
            for (Item i : list) {
                if (!i.open()) continue;
                String status = upper(i.line.get("Status"));
                i.id = existing.get(i.ref);
                i.finished = status.equals("COMPLETED") || status.equals("DONE");
                if (i.id != null) i.skip("ALREADY_EXISTS", null);
                else if (FINISHED.contains(status)) i.skip("FINISHED", status);
                else waiting.add(i);
            }
            // a task after the ones it depends on, whatever their order in the sheet
            while (!waiting.isEmpty()) {
                boolean moved = false;
                for (Item i : List.copyOf(waiting)) {
                    String dep = i.line.get("Dependency") == null ? null : upper(i.line.get("Dependency"));
                    Item on = dep == null ? null : inFile.get(dep);
                    if (on != null && on.open()) continue;
                    UUID dependsOn = null;
                    if (on == null && dep != null) {
                        dependsOn = existing.get(dep);
                        if (dependsOn == null) i.fail("DEPENDENCY_NOT_FOUND", dep);
                    } else if (on != null) {
                        dependsOn = on.id;
                        if (on.id == null && on.finished) i.note("DEPENDENCY_FINISHED", dep);
                        else if (on.id == null) i.fail("DEPENDENCY_NOT_IMPORTED", dep);
                    }
                    task(i, dependsOn);
                    waiting.remove(i);
                    moved = true;
                }
                if (!moved) {
                    waiting.forEach(i -> i.fail("DEPENDENCY_CYCLE", i.line.get("Dependency")));
                    break;
                }
            }
        }

        private void task(Item i, UUID dependsOn) {
            Line l = i.line;
            i.need("Task ID", i.ref, REF);
            i.need("Task Title", i.title, 300);
            String department = upper(i.need("Department", l.get("Department"), 40));
            Department dept = null;
            for (Department d : Department.values()) if (d.name().equals(department)) dept = d;
            if (dept == null && !department.isEmpty()) i.fail("INVALID_VALUE", "Department: " + department);
            String type = l.get("Task Type") == null ? "OTHER" : upper(l.get("Task Type"));
            String sop = i.need("SOP Reference (Related SOP/WI)", l.get("SOP Reference", "Related SOP/WI"), 100);
            String priority = upper(i.need("Priority", l.get("Priority"), 10));
            if (!priority.isEmpty() && !priority.matches("P[1-4]")) i.fail("INVALID_VALUE", "Priority: " + priority);
            UUID assignee = requirePerson(i, "Assignee (Assigned To)", l.get("Assignee", "Assigned To"));
            UUID reviewer = requirePerson(i, "Reviewer", l.get("Reviewer"));
            UUID approver = l.get("Approver") == null ? null : requirePerson(i, "Approver", l.get("Approver"));
            LocalDate start = i.needDate("Start Date", l.get("Start Date"));
            LocalDate deadline = i.needDate("Deadline", l.get("Deadline"));
            String code = l.get("Product ID");
            WorkflowProduct p = code == null ? null : byCode.get(upper(code));
            if (code != null && p == null) i.fail("UNKNOWN_PRODUCT", code);

            String status = upper(i.need("Status", l.get("Status"), 40));
            boolean stopped = STOPPED.contains(status);
            boolean checked = CHECKED.contains(status);
            boolean started = checked || RUNNING.contains(status);
            if (!status.isEmpty() && !stopped && !started && !WAITING.contains(status)) i.fail("INVALID_VALUE", "Status: " + status);
            String reason = l.get("Blocker Reason", "Blocked Reason");
            if (stopped) i.need("Blocker Reason", reason, 1000);
            String notes = "Mã Excel: " + i.ref + "\nTrạng thái trong Excel: " + status + "\n" + notes(l, "Blocker Reason", "Blocked Reason", "Input Link",
                    "Output Link", "Next Action", "Notes", "Requested By", "Parent Task ID", "Design ID", "SKU", "Campaign ID", "Creative ID", "Gate Code",
                    "QC Status", "QC Result", "Approval Status", "Revision Count");
            if (notes.length() > 2000) i.fail("TOO_LONG", "Notes (2000)");
            if (!i.open()) return;

            TaskCommand command = new TaskCommand(dept, p == null ? null : p.getId(), i.title, sop, type, priority, assignee, reviewer, approver, start,
                    deadline, dependsOn, notes, null);
            create(i, () -> {
                WorkflowTask t = taskService.takeOver(companyId, command, i.ref, started, stopped ? reason : null);
                i.id = t.getId();
                i.status = t.getStatus().name();
                assigned.merge(assignee, 1, Integer::sum);
                if (t.getBlockedKind() == BlockedKind.C2) i.note("WAITS_FOR_C2", p.getCode());
                else if (started && t.getStatus() == TaskStatus.TODO) i.note("NOT_STARTED", status);
                if (checked) i.note("CHECK_AGAIN", status);
            });
        }

        // ------------------------------------------------------------ shared

        /** The same rules as on the screens; a refusal is this row's error. */
        private void create(Item i, Runnable action) {
            try {
                action.run();
                i.result = Result.CREATE;
            } catch (ErpException e) {
                i.fail(e.getCode(), null);
            }
        }

        private UUID requirePerson(Item i, String column, String name) {
            if (i.need(column, name, 200) == null) return null;
            UUID user = person(name);
            if (user == null) i.fail("PERSON_NOT_MAPPED", name);
            return user;
        }

        /** The chosen member, otherwise the one with exactly this name. */
        private UUID person(String name) {
            String key = upper(name);
            UUID user = chosen.containsKey(key) ? chosen.get(key) : members.get(key);
            people.merge(key, new Person(name, 1, user), (a, b) -> new Person(a.name(), a.rows() + 1, user));
            return user;
        }

        private static String notes(Line l, String... columns) {
            StringBuilder s = new StringBuilder();
            for (String c : columns) if (l.get(c) != null) s.append(c).append(": ").append(l.get(c)).append('\n');
            return s.toString().strip();
        }

        Report report(String form, byte[] file) {
            List<RowView> rows = items.stream().map(i -> new RowView(i.sheet, i.line.number(), i.type, i.ref, i.title, i.result,
                    i.result == Result.CREATE ? i.status : null, i.messages)).toList();
            List<Person> names = List.copyOf(people.values());
            return new Report(form, hash(file, form + rows + names), count(Result.CREATE), count(Result.SKIP), count(Result.ERROR), rows, names, leftOut);
        }

        private long count(Result r) {
            return items.stream().filter(i -> i.result == r).count();
        }
    }

    private static String upper(String s) {
        return s == null ? "" : s.strip().toUpperCase(Locale.ROOT);
    }

    private static String hash(byte[] file, String outcome) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            d.update(file);
            return HexFormat.of().formatHex(d.digest(outcome.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
