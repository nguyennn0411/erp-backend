package com.company.erp.modules.access.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.company.erp.shared.exceptions.ErpException;

/**
 * Read model for the member directory. Joins the identity-owned {@code users} table for non-sensitive
 * display columns only (email, name, MFA flag, last login) — never password hashes or MFA secrets.
 * Sorting is restricted to an explicit column allowlist.
 */
@Repository
public class MemberQueryRepository {

    private static final Map<String, String> SORTS = Map.of(
            "fullName", "u.full_name", "email", "u.email", "status", "m.status", "joinedAt", "m.joined_at",
            "lastLoginAt", "u.last_login_at");

    public record MemberRow(UUID id, UUID userId, String email, String fullName, String status, String jobTitle,
            Instant joinedAt, boolean mfaEnabled, Instant lastLoginAt, long version) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public MemberQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Result(List<MemberRow> rows, long total) {
    }

    public Result search(UUID companyId, String q, String status, UUID roleId, int page, int size, String sort) {
        StringBuilder where = new StringBuilder(" from company_memberships m join users u on u.id = m.user_id where m.company_id = :companyId");
        MapSqlParameterSource params = new MapSqlParameterSource("companyId", companyId);
        if (status != null) {
            where.append(" and m.status = :status");
            params.addValue("status", status);
        }
        if (q != null) {
            where.append(" and (lower(u.email) like :q or lower(u.full_name) like :q or lower(coalesce(m.job_title,'')) like :q)");
            params.addValue("q", "%" + q.toLowerCase().replace("%", "\\%").replace("_", "\\_") + "%");
        }
        if (roleId != null) {
            where.append(" and exists (select 1 from role_assignments ra where ra.membership_id = m.id and ra.role_id = :roleId)");
            params.addValue("roleId", roleId);
        }
        Long total = jdbc.queryForObject("select count(*)" + where, params, Long.class);

        String orderBy = "u.full_name asc";
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            String column = SORTS.get(parts[0].trim());
            if (column == null) {
                throw ErpException.badRequest("INVALID_SORT", "Unsupported sort field: " + parts[0].trim());
            }
            orderBy = column + (parts.length > 1 && parts[1].trim().equalsIgnoreCase("desc") ? " desc" : " asc");
        }
        params.addValue("limit", size).addValue("offset", (long) page * size);
        List<MemberRow> rows = jdbc.query("select m.id, m.user_id, u.email, u.full_name, m.status, m.job_title, m.joined_at,"
                + " u.mfa_enabled, u.last_login_at, m.version" + where + " order by " + orderBy + ", m.id limit :limit offset :offset",
                params, (rs, i) -> new MemberRow(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                        rs.getString("email"), rs.getString("full_name"), rs.getString("status"), rs.getString("job_title"),
                        toInstant(rs.getTimestamp("joined_at")), rs.getBoolean("mfa_enabled"),
                        toInstant(rs.getTimestamp("last_login_at")), rs.getLong("version")));
        return new Result(rows, total == null ? 0 : total);
    }

    public long countMfaEnabled(UUID companyId) {
        Long c = jdbc.queryForObject("select count(*) from company_memberships m join users u on u.id = m.user_id"
                + " where m.company_id = :companyId and m.status = 'ACTIVE' and u.mfa_enabled = true",
                new MapSqlParameterSource("companyId", companyId), Long.class);
        return c == null ? 0 : c;
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
