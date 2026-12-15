package com.company.erp.shared.persistence;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gap-tolerant, per-company, per-year document numbers such as {@code PO-2026-00012}. The counter row is
 * updated with an atomic upsert, so concurrent requests never get the same number; it runs in the
 * caller's transaction (a rolled back document gives its number back).
 */
@Component
public class DocumentNumbers {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public DocumentNumbers(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String next(UUID companyId, String prefix) {
        int year = clock.instant().atZone(ZoneOffset.UTC).getYear();
        return "%s-%d-%05d".formatted(prefix, year, increment(companyId, prefix, year));
    }

    /** Per-day numbers such as {@code TSK-CNT-261215-01} (prefix at most 10 characters). */
    @Transactional(propagation = Propagation.MANDATORY)
    public String nextDaily(UUID companyId, String prefix, LocalDate day) {
        int yymmdd = day.getYear() % 100 * 10000 + day.getMonthValue() * 100 + day.getDayOfMonth();
        return "%s-%06d-%02d".formatted(prefix, yymmdd, increment(companyId, prefix, yymmdd));
    }

    private Integer increment(UUID companyId, String prefix, int year) {
        return jdbc.queryForObject("""
                INSERT INTO document_sequences (company_id, kind, year, next_value) VALUES (?, ?, ?, 2)
                ON CONFLICT (company_id, kind, year) DO UPDATE SET next_value = document_sequences.next_value + 1
                RETURNING next_value - 1
                """, Integer.class, companyId, prefix, year);
    }
}
