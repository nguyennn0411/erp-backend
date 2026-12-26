package com.company.erp.modules.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

/** Workbooks with the tabs and columns of the company's F01 / F26, versions 1.0 and 1.1. */
class WorkflowImportIT extends WorkflowTest {

    private static final String IMPORT = WF + "/import";
    private static final String V10 = "Task ID *|Parent Task ID|Department *|Task Type *|Task Title *|Product ID|Related SOP/WI|Requested By *|Assigned To *"
            + "|Reviewer|Approver|Priority *|Start Date *|Deadline *|Status *|Blocker Reason|Input Link *|Output Link|Days To Deadline";
    private static final String V11 = "Task ID *|Product ID|Department *|Task Name *|SOP Reference *|Assignee *|Reviewer *|Priority *|Start Date *|Deadline *"
            + "|Status *|Dependency|Output Link|Blocked Reason|Task Type|Approver|Notes";
    private static final String F01 = "Product ID *|Design / Fabric ID|Product Name (EN) *|Product Type *|Approved Version *|Target Customer (R&D) *|Price Min ($) *"
            + "|Price Max ($) *|Real Photos Link *|R&D Owner *|Source / Notes";
    private static final String SKUS = "SKU *|Product ID *|Option 1 *|Price ($) *";
    private static final String LOG = "Q ID *|Product ID *|Question *|Asked To *|Asked Date *|Answer|Status *|Impact";
    private static final Object START = 46371; // 2026-12-15 as Excel stores it
    private static final Object END = LocalDate.parse("2026-12-20");

    /** Column names separated by |, then the rows. */
    private static void tab(XSSFWorkbook b, String name, String header, List<Object[]> rows) {
        Sheet s = b.createSheet(name);
        var date = b.createCellStyle();
        date.setDataFormat(b.createDataFormat().getFormat("yyyy-mm-dd"));
        List<Object[]> all = new ArrayList<>(rows);
        all.addFirst(header.split("\\|"));
        for (int r = 0; r < all.size(); r++) {
            Row row = s.createRow(r);
            for (int c = 0; c < all.get(r).length; c++) {
                Object v = all.get(r)[c];
                Cell cell = row.createCell(c);
                if (v instanceof Number n) cell.setCellValue(n.doubleValue());
                else if (v instanceof LocalDate d) {
                    cell.setCellValue(d);
                    cell.setCellStyle(date);
                } else if (v != null) cell.setCellValue((String) v);
            }
        }
    }

    private static byte[] bytes(XSSFWorkbook b) throws Exception {
        try (b; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            b.write(out);
            return out.toByteArray();
        }
    }

    private static byte[] f26(String tab, String header, Object[]... rows) throws Exception {
        XSSFWorkbook b = new XSSFWorkbook();
        tab(b, "00_HUONG_DAN", "a|b", List.of());
        tab(b, tab, header, List.of(rows));
        // rows of the form that only hold formulas are empty
        Row empty = b.getSheet(tab).createRow(rows.length + 1);
        empty.createCell(18).setCellFormula("\"\"");
        b.getCreationHelper().createFormulaEvaluator().evaluateAll();
        return bytes(b);
    }

    private static byte[] f01(List<Object[]> products, List<Object[]> skus, List<Object[]> questions) throws Exception {
        XSSFWorkbook b = new XSSFWorkbook();
        tab(b, "01_PRODUCT", F01, products);
        tab(b, "02_VARIANTS", SKUS, skus);
        tab(b, "03_CLAIMS", "Claim ID *|Product ID *|Claim *|Status *", List.<Object[]>of(new Object[] {"CL-1", "STK-01", "Soft", "PENDING"}));
        tab(b, "05_CLARIFICATION_LOG", LOG, questions);
        return bytes(b);
    }

    private String people(Object... kv) throws Exception {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], ((Member) kv[i + 1]).userId());
        return json.writeValueAsString(m);
    }

    private JsonNode preview(byte[] file, String people) throws Exception {
        return ok(manager.client().upload(IMPORT + "/preview", file, Map.of("people", people)));
    }

    private MvcResult commit(byte[] file, String people, JsonNode preview) throws Exception {
        return manager.client().upload(IMPORT, file, Map.of("people", people, "fingerprint", preview.get("fingerprint").asString()));
    }

    private static JsonNode row(JsonNode report, String ref) {
        return StreamSupport.stream(report.get("rows").spliterator(), false).filter(r -> ref.equals(r.get("ref").asString())).findFirst().orElseThrow();
    }

    private static String outcome(JsonNode report, String ref) {
        JsonNode r = row(report, ref);
        List<String> codes = StreamSupport.stream(r.get("messages").spliterator(), false).map(m -> m.get("code").asString()).toList();
        return r.get("result").asString() + codes;
    }

    private JsonNode taskNamed(String name) throws Exception {
        for (JsonNode t : ok(owner.get(WF + "/tasks"))) if (name.equals(t.get("name").asString())) return t;
        throw new AssertionError("no task " + name);
    }

    @Test
    void f01BringsProductsWithTheirQuestionsAndLinksKnownSkus() throws Exception {
        UUID shop = id(owner.post("/api/v1/products", Map.of("name", "Stocking", "variants", List.of(Map.of("sku", "stk-01-s-cl-nb")))));
        byte[] file = f01(
                List.of(new Object[] {"STK-01", "Fabric-01", "Personalized Christmas Stocking", "Stockings", "(cần R&D)", "(cần R&D – chưa có trong nguồn)", 30.31, 52.35,
                                "(cần R&D – link ảnh)", "R&D", "OBSERVED từ website"},
                        new Object[] {"SAMPLE-ERR", null, "SAMPLE LỖI – giá min > max"}, new Object[] {"BAD ID", null, "x"}, new Object[] {"NEW-02", null, null}),
                List.of(new Object[] {"STK-01-S-CL-NB", "STK-01", "Mini (S)", 30.31}, new Object[] {"STK-01-S-CL-WB", "STK-01", "Mini (S)", 34.4}),
                List.of(new Object[] {"Q-STK01-01", "STK-01", "Trọng lượng từng size?", "R&D", 46366, null, "OPEN", "Phí ship"},
                        new Object[] {"Q-STK01-02", "STK-01", "Giới hạn thêu?", "FF", "10/12/2026", "12 ký tự", "CLOSED"},
                        new Object[] {"Q-STK01-03", "STK-01", "Chất liệu?", "FF", 46366, null, "ANSWERED"},
                        new Object[] {"Q-ERR", "SAMPLE-ERR", "Mẫu", "FF", 46366, null, "OPEN"}, new Object[] {"Q-9", "PRD-NOPE", "Gì?", "FF", 46366, null, "OPEN"}));

        JsonNode p = preview(file, people("r&d", rnd));
        assertThat(p.get("form").asString()).isEqualTo("F01");
        assertThat(outcome(p, "STK-01")).isEqualTo("CREATE[INCOMPLETE, SKU_LINKED]");
        assertThat(p.toString()).contains("Approved Version, Target Customer, Real Photos Link", "\"1/2\"");
        assertThat(outcome(p, "SAMPLE-ERR")).isEqualTo("SKIP[SAMPLE]");
        assertThat(outcome(p, "BAD ID")).isEqualTo("ERROR[INVALID_VALUE]");
        assertThat(outcome(p, "NEW-02")).isEqualTo("ERROR[MISSING_FIELD]");
        assertThat(outcome(p, "Q-STK01-03")).isEqualTo("ERROR[MISSING_FIELD]");
        assertThat(outcome(p, "Q-ERR")).isEqualTo("SKIP[SAMPLE]");
        assertThat(outcome(p, "Q-9")).isEqualTo("ERROR[UNKNOWN_PRODUCT]");
        assertThat(p.get("notImported").get(0).get("sheet").asString()).isEqualTo("03_CLAIMS");
        assertThat(ok(owner.get(WF + "/products")).size()).as("a preview writes nothing").isZero();

        assertThat(ok(commit(file, people("r&d", rnd), p)).get("created").asInt()).isEqualTo(3);
        JsonNode row = ok(owner.get(WF + "/products")).get(0);
        JsonNode d = ok(owner.get(WF + "/products/" + row.get("id").asString()));
        assertThat(d.get("erpProductId").asString()).isEqualTo(shop.toString());
        assertThat(d.get("ownerUserId").asString()).isEqualTo(rnd.userId().toString());
        assertThat(d.get("note").asString()).contains("Price Min: 30.31", "OBSERVED").doesNotContain("cần R&D");
        assertThat(d.toString()).contains("Ảnh hưởng: Phí ship", "12 ký tự");
        assertThat(row.toString()).contains("PENDING"); // the hand-off still has to be confirmed here

        JsonNode again = preview(file, people("r&d", rnd));
        assertThat(again.get("created").asInt()).isZero();
        assertThat(outcome(again, "STK-01")).isEqualTo("SKIP[ALREADY_EXISTS]");
        assertThat(outcome(again, "Q-STK01-01")).isEqualTo("SKIP[ALREADY_EXISTS]");
        refused(commit(file, people("r&d", rnd), again), "IMPORT_NOTHING");
    }

    @Test
    void f26BringsOpenTasksWithoutTakingOverApprovals() throws Exception {
        completeC2(product("STK-01", true));
        product("STK-02", false);
        byte[] file = f26("01_TASKS", V10,
                new Object[] {"TSK-RND-261210-01", null, "RND", "RESEARCH", "Chạy", "STK-01", "SYS-01", "GĐ", "R&D", "QL", "GĐ", "P1", START, END, "SELF_QC", null, "https://in"},
                new Object[] {"TSK-CNT-261210-01", null, "CNT", "COPY", "Đã duyệt ngoài", "STK-01", "MKT-IV01", "GĐ", "Content A", "QL", null, "P2", START, END, "APPROVED", null, "x", "https://out"},
                new Object[] {"TSK-CNT-261210-02", null, "CNT", "COPY", "Chờ C2", "stk-02", "MKT-IV01", "GĐ", "Content A", "QL", null, "P2", START, END, "IN_PROGRESS"},
                new Object[] {"TSK-SYS-261210-01", null, "SYS", "OTHER", "Tạm dừng", null, "SYS-01", "GĐ", "R&D", "QL", null, "P3", START, END, "ON_HOLD", "Chờ ngân sách"},
                new Object[] {"TSK-SYS-261210-02", null, "SYS", "OTHER", "Kẹt không lý do", null, "SYS-01", "GĐ", "R&D", "QL", null, "P3", START, END, "BLOCKED"},
                new Object[] {"TSK-SYS-261210-03", null, "SYS", "OTHER", "Xong rồi", null, null, "GĐ", "Người cũ", null, null, "P3", START, END, "COMPLETED"},
                new Object[] {"TSK-SYS-261210-04", null, "SYS", "OTHER", "Trùng", null, "SYS-01", "GĐ", "R&D", "QL", null, "P3", START, END, "READY"},
                new Object[] {"TSK-SYS-261210-04", null, "SYS", "OTHER", "Trùng", null, "SYS-01", "GĐ", "R&D", "QL", null, "P3", START, END, "READY"},
                new Object[] {"TSK-SYS-261210-05", null, "SYS", "OTHER", "Hạn trước", null, "SYS-01", "GĐ", "R&D", "QL", null, "P3", END, START, "READY"},
                new Object[] {"TSK-SYS-261210-06", null, "SYS", "OTHER", "Người lạ", null, null, "GĐ", "Nam", "QL", null, "P9", "mai", END, "READY"},
                new Object[] {"TSK-SYS-261210-07", null, "SYS", "OTHER", "Tự QC", null, "SYS-01", "GĐ", "QL", "QL", null, "P3", START, END, "READY"},
                new Object[] {"TSK-SYS-261210-08", null, "SYS", "OTHER", "SAMPLE – mẫu", null, null, "GĐ", "AI", null, null, "P3", START, END, "READY"});
        String who = people("R&D", rnd, "QL", manager, "GĐ", director, "Content A", content);
        JsonNode p = preview(file, who);
        assertThat(p.get("form").asString()).isEqualTo("F26");
        assertThat(p.get("created").asInt()).isEqualTo(4);
        assertThat(p.get("rows").size()).isEqualTo(12);
        assertThat(outcome(p, "TSK-RND-261210-01")).isEqualTo("CREATE[]");
        assertThat(outcome(p, "TSK-CNT-261210-01")).isEqualTo("CREATE[CHECK_AGAIN]");
        assertThat(outcome(p, "TSK-CNT-261210-02")).isEqualTo("CREATE[WAITS_FOR_C2]");
        assertThat(outcome(p, "TSK-SYS-261210-02")).isEqualTo("ERROR[MISSING_FIELD]");
        assertThat(outcome(p, "TSK-SYS-261210-03")).isEqualTo("SKIP[FINISHED]");
        assertThat(outcome(p, "TSK-SYS-261210-04")).isEqualTo("ERROR[DUPLICATE_ID]");
        assertThat(outcome(p, "TSK-SYS-261210-05")).isEqualTo("ERROR[DEADLINE_BEFORE_START]");
        assertThat(outcome(p, "TSK-SYS-261210-06")).isEqualTo("ERROR[MISSING_FIELD, INVALID_VALUE, PERSON_NOT_MAPPED, INVALID_VALUE]");
        assertThat(outcome(p, "TSK-SYS-261210-07")).isEqualTo("ERROR[SELF_REVIEW]");
        assertThat(outcome(p, "TSK-SYS-261210-08")).isEqualTo("SKIP[SAMPLE]");
        assertThat(p.get("people").toString()).contains("\"Nam\"").doesNotContain("Người cũ", "\"AI\"");
        assertThat(ok(owner.get(WF + "/tasks")).size()).isZero();

        // only what was shown is imported: another mapping or file needs its own preview
        refused(commit(file, people("R&D", rnd, "QL", manager, "GĐ", director, "Content A", content, "Nam", web), p), "IMPORT_CHANGED");
        ok(commit(file, who, p));
        assertThat(ok(owner.get(WF + "/tasks")).size()).isEqualTo(4);
        assertThat(taskNamed("Chạy").get("status").asString()).isEqualTo("IN_PROGRESS");
        JsonNode approved = taskNamed("Đã duyệt ngoài");
        assertThat(approved.get("status").asString()).isEqualTo("IN_PROGRESS");
        assertThat(approved.get("qcResult").asString()).isEqualTo("PENDING");
        assertThat(ok(owner.get(WF + "/tasks/" + approved.get("id").asString())).toString()).contains("Mã Excel: TSK-CNT-261210-01", "Output Link: https://out", "APPROVED");
        assertThat(taskNamed("Chờ C2").get("status").asString()).isEqualTo("BLOCKED");
        assertThat(taskNamed("Tạm dừng").toString()).contains("EXTERNAL", "Chờ ngân sách");
        String notices = ok(rnd.client().get("/api/v1/notifications")).toString();
        assertThat(notices).contains("TASKS_IMPORTED", "\"count\":\"2\"").doesNotContain("TASK_ASSIGNED");

        assertThat(preview(file, who).get("created").asInt()).isZero();
    }

    @Test
    void f26Version11KeepsDependenciesWhateverTheOrder() throws Exception {
        Object[][] rows = {
                {"T-3", null, "SYS", "Ba", "SYS-01", "R&D", "QL", "P2", START, END, "IN_PROGRESS", "T-2"},
                {"T-2", null, "SYS", "Hai", "SYS-01", "R&D", "QL", "P2", START, END, "TODO", "T-1"},
                {"T-1", null, "SYS", "Một", "SYS-01", "R&D", "QL", "P2", START, END, "DONE"},
                {"T-4", null, "SYS", "Bốn", "SYS-01", "R&D", "QL", "P2", START, END, "TODO", "T-5"},
                {"T-5", null, "SYS", "Năm", "SYS-01", "R&D", "QL", "P2", START, END, "TODO", "T-4"},
                {"T-6", null, "SYS", "Sáu", "SYS-01", "R&D", "QL", "P2", START, END, "TODO", "T-404"},
                {"T-7", null, "SYS", "Bảy", "SYS-01", "R&D", "QL", "P2", null, END, "TODO"},
                {"T-8", null, "SYS", "Tám", "SYS-01", "R&D", "QL", "P2", START, END, "TODO", "T-7"}};
        String who = people("R&D", rnd, "QL", manager);
        byte[] file = f26("01_MASTER_TASKS", V11, rows);
        JsonNode p = preview(file, who);
        assertThat(outcome(p, "T-3")).isEqualTo("CREATE[NOT_STARTED]");
        assertThat(outcome(p, "T-2")).isEqualTo("CREATE[DEPENDENCY_FINISHED]");
        assertThat(outcome(p, "T-4")).isEqualTo("ERROR[DEPENDENCY_CYCLE]");
        assertThat(outcome(p, "T-6")).isEqualTo("ERROR[DEPENDENCY_NOT_FOUND]");
        assertThat(outcome(p, "T-8")).isEqualTo("ERROR[DEPENDENCY_NOT_IMPORTED]");
        ok(commit(file, who, p));
        assertThat(taskNamed("Ba").get("status").asString()).isEqualTo("TODO");
        assertThat(taskNamed("Ba").toString()).contains(taskNamed("Hai").get("number").asString());

        // corrected rows follow later and find the earlier ones
        rows[6][8] = START;
        rows[5][11] = "T-3";
        file = f26("01_MASTER_TASKS", V11, rows);
        p = preview(file, who);
        assertThat(p.get("created").asInt()).isEqualTo(3);
        ok(commit(file, who, p));
        assertThat(ok(owner.get(WF + "/tasks")).size()).isEqualTo(5);
    }

    @Test
    void namesOfTeamMembersAreRecognisedAndOnlyManagersImport() throws Exception {
        byte[] file = f26("01_MASTER_TASKS", V11, new Object[] {"T-1", null, "SYS", "Một", "SYS-01", "member RND", "Member manager", "P2", START, END, "TODO"});
        JsonNode p = preview(file, "{}");
        assertThat(p.get("created").asInt()).isEqualTo(1);
        assertThat(p.get("people").get(0).get("userId").asString()).isEqualTo(rnd.userId().toString());
        assertThat(outcome(preview(file, "{\"Member RND\":null}"), "T-1")).isEqualTo("ERROR[PERSON_NOT_MAPPED]");
        // somebody else's id is no team member
        assertThat(outcome(preview(file, "{\"Member RND\":\"" + UUID.randomUUID() + "\"}"), "T-1")).isEqualTo("ERROR[ASSIGNEE_NOT_IN_TEAM]");

        assertThat(status(rnd.client().upload(IMPORT + "/preview", file, Map.of()))).isEqualTo(403);
        assertThat(status(rnd.client().upload(IMPORT, file, Map.of("fingerprint", p.get("fingerprint").asString())))).isEqualTo(403);
    }

    @Test
    void unreadableFilesAreRefused() throws Exception {
        for (byte[] bad : List.of(new byte[0], "Task ID,Name".getBytes(), new byte[] {'P', 'K', 3, 4, 0, 0})) {
            refused(manager.client().upload(IMPORT + "/preview", bad, Map.of()), "IMPORT_INVALID_FILE");
        }
        XSSFWorkbook other = new XSSFWorkbook();
        tab(other, "KPI", "a|b|c|d", List.of());
        refused(manager.client().upload(IMPORT + "/preview", bytes(other), Map.of()), "IMPORT_UNKNOWN_FORM");

        ByteArrayOutputStream bomb = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bomb)) {
            z.putNextEntry(new ZipEntry("xl/workbook.xml"));
            byte[] zeros = new byte[1024 * 1024];
            for (int i = 0; i < 41; i++) z.write(zeros);
        }
        refused(manager.client().upload(IMPORT + "/preview", bomb.toByteArray(), Map.of()), "IMPORT_TOO_LARGE");
        Object[][] many = IntStream.range(0, 1001).mapToObj(i -> new Object[] {"T-" + i, null, "SYS", "x"}).toArray(Object[][]::new);
        refused(manager.client().upload(IMPORT + "/preview", f26("01_TASKS", V11, many), Map.of()), "IMPORT_TOO_LARGE");
        refused(manager.client().upload(IMPORT + "/preview", bytes(new XSSFWorkbook()), Map.of("people", "[1")), "BAD_REQUEST");
    }
}
