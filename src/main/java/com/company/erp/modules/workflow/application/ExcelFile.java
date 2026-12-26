package com.company.erp.modules.workflow.application;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipInputStream;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import com.company.erp.shared.exceptions.ErpException;

/** The tabs of an .xlsx file as rows addressed by column name, so the order of the columns does not matter. */
final class ExcelFile {

    /** Unpacked size; the company's own files are below 2 MB. A small file can unpack to gigabytes. */
    private static final long MAX_UNPACKED = 40L * 1024 * 1024;
    private static final int MAX_ROWS = 1000;
    private static final int HEADER_CELLS = 4;
    private static final List<DateTimeFormatter> DATES = List.of(DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT));

    /** {@code number}: as Excel shows it. */
    record Line(int number, Map<String, String> cells) {

        /** The first filled column of these names; placeholders such as "(cần R&D)" count as empty. */
        String get(String... names) {
            for (String n : names) {
                String v = cells.get(key(n));
                if (v != null && !v.equals("-") && !v.equals("—") && !v.toLowerCase(Locale.ROOT).startsWith("(cần")) return v;
            }
            return null;
        }
    }

    private final Map<String, List<Line>> tabs;

    private ExcelFile(Map<String, List<Line>> tabs) {
        this.tabs = tabs;
    }

    static ExcelFile read(byte[] file) {
        checkSize(file);
        try (XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(file))) {
            Map<String, List<Line>> tabs = new LinkedHashMap<>();
            for (Sheet s : book) tabs.put(s.getSheetName().trim().toUpperCase(Locale.ROOT), lines(s));
            return new ExcelFile(tabs);
        } catch (IOException | RuntimeException e) {
            if (e instanceof ErpException x) throw x;
            throw invalid();
        }
    }

    boolean has(String tab) {
        return tabs.containsKey(tab);
    }

    List<Line> tab(String tab) {
        List<Line> lines = tabs.getOrDefault(tab, List.of());
        if (lines.size() > MAX_ROWS) throw ErpException.badRequest("IMPORT_TOO_LARGE", "At most " + MAX_ROWS + " rows per tab");
        return lines;
    }

    /** A date cell, an Excel day number or a text such as 2026-12-10 or 10/12/2026; null when it is none of them. */
    static LocalDate date(String v) {
        for (DateTimeFormatter f : DATES) {
            try {
                return LocalDate.parse(v, f);
            } catch (DateTimeParseException e) {
                // next format
            }
        }
        return v.matches("[3-6]\\d{4}(\\.\\d+)?") ? DateUtil.getLocalDateTime(Double.parseDouble(v)).toLocalDate() : null;
    }

    private static ErpException invalid() {
        return ErpException.badRequest("IMPORT_INVALID_FILE", "The file is not a readable .xlsx workbook");
    }

    private static void checkSize(byte[] file) {
        long total = 0;
        byte[] buffer = new byte[8192];
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file))) {
            boolean any = false;
            while (zip.getNextEntry() != null) {
                any = true;
                for (int n; (n = zip.read(buffer)) > 0;) {
                    total += n;
                    if (total > MAX_UNPACKED) throw ErpException.badRequest("IMPORT_TOO_LARGE", "The workbook is too large");
                }
            }
            if (!any) throw invalid();
        } catch (IOException | IllegalArgumentException e) {
            throw invalid();
        }
    }

    /** Below the header row (the first with several filled cells); rows without any value are left out. */
    private static List<Line> lines(Sheet sheet) {
        Map<Integer, String> header = null;
        List<Line> out = new ArrayList<>();
        for (Row row : sheet) {
            Map<Integer, String> values = new LinkedHashMap<>();
            for (Cell c : row) {
                String v = text(c);
                if (v != null) values.put(c.getColumnIndex(), v);
            }
            if (header == null) {
                if (values.size() >= HEADER_CELLS) {
                    header = new HashMap<>();
                    for (var e : values.entrySet()) header.put(e.getKey(), key(e.getValue()));
                }
                continue;
            }
            Map<String, String> cells = new HashMap<>();
            for (var e : values.entrySet()) {
                String name = header.get(e.getKey());
                if (name != null) cells.putIfAbsent(name, e.getValue());
            }
            if (!cells.isEmpty()) out.add(new Line(row.getRowNum() + 1, cells));
        }
        return out;
    }

    /** "Price Min ($) *" → "pricemin": both versions of the forms differ only in such decorations. */
    private static String key(String header) {
        return header.toLowerCase(Locale.ROOT).replaceAll("\\([^)]*\\)", "").replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private static String text(Cell c) {
        CellType type = c.getCellType() == CellType.FORMULA ? c.getCachedFormulaResultType() : c.getCellType();
        String v = switch (type) {
            case STRING -> c.getStringCellValue();
            case NUMERIC -> DateUtil.isCellDateFormatted(c) && DateUtil.isValidExcelDate(c.getNumericCellValue())
                    ? c.getLocalDateTimeCellValue().toLocalDate().toString()
                    : new BigDecimal(Double.toString(c.getNumericCellValue())).stripTrailingZeros().toPlainString();
            case BOOLEAN -> String.valueOf(c.getBooleanCellValue());
            default -> null;
        };
        return v == null || v.isBlank() ? null : v.strip();
    }
}
