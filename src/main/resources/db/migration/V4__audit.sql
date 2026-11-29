-- Audit module: append-only activity log. No foreign keys so records survive deletion of the subject.

CREATE TABLE audit_logs (
    id            uuid PRIMARY KEY,
    company_id    uuid,
    actor_user_id uuid,
    actor_email   varchar(320),
    action        varchar(100) NOT NULL,
    resource_type varchar(50),
    resource_id   varchar(100),
    summary       varchar(500),
    details       jsonb,
    ip_address    varchar(64),
    user_agent    varchar(500),
    created_at    timestamptz  NOT NULL
);

CREATE INDEX ix_audit_company_time ON audit_logs (company_id, created_at DESC);
CREATE INDEX ix_audit_actor_time ON audit_logs (actor_user_id, created_at DESC);
CREATE INDEX ix_audit_company_action ON audit_logs (company_id, action);

CREATE FUNCTION audit_logs_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_logs is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_audit_logs_append_only BEFORE UPDATE OR DELETE ON audit_logs
    FOR EACH ROW EXECUTE FUNCTION audit_logs_append_only();
