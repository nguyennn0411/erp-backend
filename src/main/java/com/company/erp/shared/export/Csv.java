package com.company.erp.shared.export;

import java.util.List;

/**
 * RFC 4180 CSV writer with spreadsheet formula-injection protection: cells starting with = + - @ or a
 * control character are prefixed with an apostrophe so Excel/Sheets treat them as text.
 */
public final class Csv {

    private final StringBuilder out = new StringBuilder("﻿"); // BOM so Excel opens UTF-8 correctly

    public Csv row(List<?> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) out.append(',');
            out.append(cell(cells.get(i)));
        }
        out.append("\r\n");
        return this;
    }

    public Csv row(Object... cells) {
        return row(java.util.Arrays.asList(cells));
    }

    public static String cell(Object value) {
        if (value == null) return "";
        String s = value.toString();
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0 && !(value instanceof Number)) {
            s = "'" + s;
        }
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    /** HTTP download response for CSV bytes. */
    public static org.springframework.http.ResponseEntity<byte[]> download(byte[] body, String filename) {
        return org.springframework.http.ResponseEntity.ok()
                .header("Content-Type", "text/csv; charset=UTF-8")
                .header("Content-Disposition", "attachment; filename=\"" + filename + "\"")
                .body(body);
    }

    public byte[] bytes() {
        return out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }
}
