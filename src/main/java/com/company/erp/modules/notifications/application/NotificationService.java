package com.company.erp.modules.notifications.application;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.notifications.NotificationEvent;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.CurrentUser;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Every query is limited to the current user in the current company; there is no way to read somebody else's inbox. */
@Service
public class NotificationService {

    private static final Duration KEEP = Duration.ofDays(180);
    private static final TypeReference<Map<String, String>> PARAMS = new TypeReference<>() {
    };

    public record NotificationView(UUID id, long seq, String kind, String subjectType, UUID subjectId, Map<String, String> params, Instant createdAt,
            boolean read) {
    }

    private final JdbcTemplate jdbc;
    private final AccessControl access;
    private final Clock clock;
    private final JsonMapper json = JsonMapper.builder().build();

    public NotificationService(JdbcTemplate jdbc, AccessControl access, Clock clock) {
        this.jdbc = jdbc;
        this.access = access;
        this.clock = clock;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(NotificationEvent e) {
        String params = json.writeValueAsString(e.params());
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.batchUpdate("""
                INSERT INTO notifications (id, company_id, user_id, kind, subject_type, subject_id, params, dedupe_key, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?) ON CONFLICT (company_id, user_id, dedupe_key) DO NOTHING
                """, e.recipients().stream().map(userId -> new Object[] { UUID.randomUUID(), e.companyId(), userId, e.kind(), e.subjectType(),
                e.subjectId(), params, e.dedupeKey(), now }).toList());
    }

    @Transactional(readOnly = true)
    public PageResponse<NotificationView> list(boolean unread, int page, int size) {
        UUID companyId = access.requireCompanyId();
        UUID me = CurrentUser.id();
        String where = " FROM notifications WHERE company_id = ? AND user_id = ?" + (unread ? " AND read_at IS NULL" : "");
        long total = count(where, companyId, me);
        List<NotificationView> items = jdbc.query("SELECT id, seq, kind, subject_type, subject_id, params, created_at, read_at" + where
                + " ORDER BY seq DESC LIMIT ? OFFSET ?", (r, n) -> new NotificationView(r.getObject("id", UUID.class), r.getLong("seq"),
                r.getString("kind"), r.getString("subject_type"), r.getObject("subject_id", UUID.class), json.readValue(r.getString("params"), PARAMS),
                r.getTimestamp("created_at").toInstant(), r.getTimestamp("read_at") != null), companyId, me, size, (long) page * size);
        return new PageResponse<>(items, page, size, total, (int) ((total + size - 1) / size));
    }

    @Transactional(readOnly = true)
    public long unread() {
        return count(" FROM notifications WHERE company_id = ? AND user_id = ? AND read_at IS NULL", access.requireCompanyId(), CurrentUser.id());
    }

    @Transactional
    public void read(UUID id) {
        int found = jdbc.update("UPDATE notifications SET read_at = coalesce(read_at, ?) WHERE id = ? AND company_id = ? AND user_id = ?",
                Timestamp.from(clock.instant()), id, access.requireCompanyId(), CurrentUser.id());
        if (found == 0) throw ErpException.notFound("notification");
    }

    /** Everything up to the latest one the reader has seen; what arrived since stays unread. */
    @Transactional
    public void readAll(long upTo) {
        jdbc.update("UPDATE notifications SET read_at = ? WHERE company_id = ? AND user_id = ? AND read_at IS NULL AND seq <= ?",
                Timestamp.from(clock.instant()), access.requireCompanyId(), CurrentUser.id(), upTo);
    }

    @Scheduled(fixedDelayString = "PT24H", initialDelayString = "PT10M")
    @Transactional
    void deleteOld() {
        jdbc.update("DELETE FROM notifications WHERE created_at < ?", Timestamp.from(clock.instant().minus(KEEP)));
    }

    private long count(String from, UUID companyId, UUID userId) {
        Long n = jdbc.queryForObject("SELECT count(*)" + from, Long.class, companyId, userId);
        return n == null ? 0 : n;
    }
}
