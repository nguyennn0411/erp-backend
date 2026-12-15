package com.company.erp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.company.erp.support.IntegrationTest;

/** Migrations apply cleanly on an empty PostgreSQL and database-level safeguards hold. */
class MigrationIT extends IntegrationTest {

    @Autowired
    Flyway flyway;
    @Autowired
    JdbcTemplate jdbc;

    @Test
    void allMigrationsAppliedSuccessfully() {
        var applied = flyway.info().applied();
        assertThat(applied).hasSizeGreaterThanOrEqualTo(4);
        assertThat(Arrays.stream(applied).allMatch(m -> m.getState() == MigrationState.SUCCESS)).isTrue();
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void permissionCatalogIsSeeded() {
        Integer count = jdbc.queryForObject("select count(*) from permissions", Integer.class);
        assertThat(count).isEqualTo(21 + 45 + 19 + 25 + 3 + 3);
    }

    @Test
    void auditLogIsAppendOnly() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into audit_logs (id, action, created_at) values (?, 'test.event', now())", id);
        assertThatThrownBy(() -> jdbc.update("update audit_logs set action = 'tampered' where id = ?", id))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("delete from audit_logs where id = ?", id)).hasMessageContaining("append-only");
    }

    @Test
    void databaseRejectsCrossTenantRoleAssignment() {
        UUID user = createUser("dbguard", false).getId();
        UUID c1 = UUID.randomUUID();
        UUID c2 = UUID.randomUUID();
        for (UUID c : new UUID[] {c1, c2}) {
            jdbc.update("insert into companies (id, code, name, created_at, updated_at) values (?, ?, 'x', now(), now())", c,
                    "DB" + c.toString().substring(0, 8));
        }
        UUID roleInC2 = UUID.randomUUID();
        jdbc.update("insert into roles (id, company_id, code, name, created_at, updated_at) values (?, ?, 'R', 'R', now(), now())",
                roleInC2, c2);
        UUID membershipInC1 = UUID.randomUUID();
        jdbc.update("insert into company_memberships (id, company_id, user_id, joined_at, created_at, updated_at)"
                + " values (?, ?, ?, now(), now(), now())", membershipInC1, c1, user);

        assertThatThrownBy(() -> jdbc.update("insert into role_assignments (id, membership_id, role_id, scope_type, created_at)"
                + " values (?, ?, ?, 'COMPANY', now())", UUID.randomUUID(), membershipInC1, roleInC2))
                .hasMessageContaining("does not belong to the company");
    }

    @Test
    void emailsMustBeStoredLowercase() {
        assertThatThrownBy(() -> jdbc.update("insert into users (id, email, full_name, password_hash, created_at, updated_at)"
                + " values (?, 'Upper@X.vn', 'x', 'x', now(), now())", UUID.randomUUID()))
                .hasMessageContaining("ck_users_email_lower");
    }
}
