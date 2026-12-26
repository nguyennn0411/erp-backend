-- In-app notifications. The text is made by the client from kind + params, so it follows the reader's language.

CREATE TABLE notifications (
    id           uuid PRIMARY KEY,
    seq          bigint GENERATED ALWAYS AS IDENTITY,
    company_id   uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    user_id      uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind         varchar(40)  NOT NULL,
    subject_type varchar(30),
    subject_id   uuid,
    params       jsonb        NOT NULL DEFAULT '{}',
    dedupe_key   varchar(60),
    created_at   timestamptz  NOT NULL,
    read_at      timestamptz,
    CONSTRAINT ck_notifications_subject CHECK ((subject_type IS NULL) = (subject_id IS NULL)),
    CONSTRAINT ux_notifications_dedupe UNIQUE (company_id, user_id, dedupe_key)
);
CREATE INDEX ix_notifications_inbox ON notifications (company_id, user_id, seq DESC);
CREATE INDEX ix_notifications_unread ON notifications (company_id, user_id) WHERE read_at IS NULL;
CREATE INDEX ix_notifications_age ON notifications (created_at);
