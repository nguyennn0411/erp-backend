-- Identity module: user accounts, MFA recovery codes.

CREATE TABLE users (
    id                     uuid PRIMARY KEY,
    email                  varchar(320) NOT NULL,
    full_name              varchar(200) NOT NULL,
    password_hash          varchar(255) NOT NULL,
    status                 varchar(20)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'DISABLED')),
    super_admin            boolean      NOT NULL DEFAULT false,
    must_change_password   boolean      NOT NULL DEFAULT false,
    mfa_enabled            boolean      NOT NULL DEFAULT false,
    mfa_secret_enc         varchar(512),
    mfa_pending_secret_enc varchar(512),
    mfa_last_used_step     bigint,
    failed_login_attempts  integer      NOT NULL DEFAULT 0,
    locked_until           timestamptz,
    last_login_at          timestamptz,
    password_changed_at    timestamptz,
    locale                 varchar(10)  NOT NULL DEFAULT 'vi',
    version                bigint       NOT NULL DEFAULT 0,
    created_at             timestamptz  NOT NULL,
    updated_at             timestamptz  NOT NULL,
    CONSTRAINT ck_users_email_lower CHECK (email = lower(email)),
    CONSTRAINT ck_users_mfa_secret CHECK (NOT mfa_enabled OR mfa_secret_enc IS NOT NULL)
);

CREATE UNIQUE INDEX ux_users_email ON users (email);

COMMENT ON COLUMN users.mfa_secret_enc IS 'AES-256-GCM encrypted TOTP secret (application key)';

CREATE TABLE user_recovery_codes (
    id         uuid PRIMARY KEY,
    user_id    uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    code_hash  varchar(128) NOT NULL,
    used_at    timestamptz,
    created_at timestamptz  NOT NULL
);

CREATE INDEX ix_recovery_codes_user ON user_recovery_codes (user_id) WHERE used_at IS NULL;
