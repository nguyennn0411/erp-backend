-- Operations workflow, stage 1 (from the company's F01 / F26 / F27 V1.1 spreadsheets):
-- team roles (F26 tab 09), product pipeline with the C2 hand-off gate (F26 tab 02, F01 tab 06), tasks with the
-- 7 statuses (F26 tab 01) and the QC / approval log (F27 tab 01).

CREATE TABLE wf_team_members (
    id          uuid PRIMARY KEY,
    company_id  uuid        NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    user_id     uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role_code   varchar(10) NOT NULL CHECK (role_code IN ('GD', 'QL', 'CT', 'DES', 'VE', 'WEB', 'ADS', 'RND', 'FF')),
    department  varchar(10) NOT NULL CHECK (department IN ('RND', 'CNT', 'IMV', 'WEB', 'ADS', 'FUL', 'SYS')),
    can_review  boolean     NOT NULL DEFAULT false,
    can_approve boolean     NOT NULL DEFAULT false,
    active      boolean     NOT NULL DEFAULT true,
    version     bigint      NOT NULL DEFAULT 0,
    created_at  timestamptz NOT NULL,
    updated_at  timestamptz NOT NULL,
    CONSTRAINT ux_wf_team_user UNIQUE (company_id, user_id)
);

CREATE TABLE wf_products (
    id               uuid PRIMARY KEY,
    company_id       uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    code             varchar(40)  NOT NULL,
    name             varchar(300) NOT NULL,
    erp_product_id   uuid         REFERENCES products (id) ON DELETE SET NULL,
    owner_user_id    uuid         REFERENCES users (id) ON DELETE SET NULL,
    target_launch    date,
    note             varchar(2000),
    c2_status        varchar(20)  NOT NULL DEFAULT 'PENDING' CHECK (c2_status IN ('PENDING', 'SUBMITTED', 'HANDOFF_COMPLETE')),
    c2_submitted_by  uuid         REFERENCES users (id) ON DELETE SET NULL,
    c2_submitted_at  timestamptz,
    c2_approved_by   uuid         REFERENCES users (id) ON DELETE SET NULL,
    c2_approved_at   timestamptz,
    -- Until the C3 Go-Live screen exists (stage 2) an approver confirms the F27 result here, with evidence.
    web_eligible     boolean      NOT NULL DEFAULT false,
    ads_eligible     boolean      NOT NULL DEFAULT false,
    c3_evidence      varchar(1000),
    version          bigint       NOT NULL DEFAULT 0,
    created_at       timestamptz  NOT NULL,
    updated_at       timestamptz  NOT NULL,
    CONSTRAINT ux_wf_products_company_id UNIQUE (company_id, id),
    CONSTRAINT ck_wf_products_web_after_c2 CHECK (NOT web_eligible OR c2_status = 'HANDOFF_COMPLETE'),
    CONSTRAINT ck_wf_products_ads_after_web CHECK (NOT ads_eligible OR web_eligible)
);
CREATE UNIQUE INDEX ux_wf_products_code ON wf_products (company_id, upper(code));

CREATE TABLE wf_c2_items (
    id         uuid PRIMARY KEY,
    company_id uuid        NOT NULL,
    product_id uuid        NOT NULL,
    item_no    integer     NOT NULL CHECK (item_no BETWEEN 1 AND 13),
    status     varchar(10) NOT NULL DEFAULT 'MISSING' CHECK (status IN ('OK', 'MISSING', 'NA')),
    note       varchar(1000),
    updated_by uuid        REFERENCES users (id) ON DELETE SET NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT ux_wf_c2_items UNIQUE (product_id, item_no),
    CONSTRAINT ck_wf_c2_na CHECK (status <> 'NA' OR item_no = 4),
    CONSTRAINT fk_wf_c2_items_product FOREIGN KEY (company_id, product_id) REFERENCES wf_products (company_id, id) ON DELETE CASCADE
);

CREATE TABLE wf_questions (
    id          uuid PRIMARY KEY,
    company_id  uuid          NOT NULL,
    product_id  uuid          NOT NULL,
    question    varchar(1000) NOT NULL,
    asked_to    varchar(100)  NOT NULL,
    asked_by    uuid          REFERENCES users (id) ON DELETE SET NULL,
    asked_at    timestamptz   NOT NULL,
    answer      varchar(2000),
    answered_by uuid          REFERENCES users (id) ON DELETE SET NULL,
    answered_at timestamptz,
    CONSTRAINT fk_wf_questions_product FOREIGN KEY (company_id, product_id) REFERENCES wf_products (company_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_wf_questions_answer CHECK ((answer IS NULL) = (answered_at IS NULL))
);
CREATE INDEX ix_wf_questions_product ON wf_questions (company_id, product_id);

CREATE TABLE wf_tasks (
    id                 uuid PRIMARY KEY,
    company_id         uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    number             varchar(30)  NOT NULL,
    product_id         uuid,
    department         varchar(10)  NOT NULL CHECK (department IN ('RND', 'CNT', 'IMV', 'WEB', 'ADS', 'FUL', 'SYS')),
    name               varchar(300) NOT NULL,
    sop_ref            varchar(100) NOT NULL,
    task_type          varchar(30)  NOT NULL DEFAULT 'OTHER',
    priority           varchar(2)   NOT NULL CHECK (priority IN ('P1', 'P2', 'P3', 'P4')),
    assignee_id        uuid         NOT NULL REFERENCES users (id),
    reviewer_id        uuid         NOT NULL REFERENCES users (id),
    approver_id        uuid         REFERENCES users (id),
    start_date         date         NOT NULL,
    deadline           date         NOT NULL,
    status             varchar(20)  NOT NULL
        CHECK (status IN ('TODO', 'IN_PROGRESS', 'QC_PENDING', 'REVISION', 'APPROVED', 'DONE', 'BLOCKED', 'CANCELLED')),
    depends_on_id      uuid,
    blocked_kind       varchar(10)  CHECK (blocked_kind IN ('C2', 'TASK', 'EXTERNAL')),
    blocked_reason     varchar(1000),
    blocked_from       varchar(20),
    output_link        varchar(1000),
    output_version     varchar(20),
    qc_result          varchar(10)  NOT NULL DEFAULT 'PENDING' CHECK (qc_result IN ('PENDING', 'PASS', 'FAIL')),
    revision_count     integer      NOT NULL DEFAULT 0,
    completed_on       date,
    notes              varchar(2000),
    version            bigint       NOT NULL DEFAULT 0,
    created_at         timestamptz  NOT NULL,
    updated_at         timestamptz  NOT NULL,
    CONSTRAINT ux_wf_tasks_company_id UNIQUE (company_id, id),
    CONSTRAINT ux_wf_tasks_number UNIQUE (company_id, number),
    CONSTRAINT fk_wf_tasks_product FOREIGN KEY (company_id, product_id) REFERENCES wf_products (company_id, id),
    CONSTRAINT fk_wf_tasks_dependency FOREIGN KEY (company_id, depends_on_id) REFERENCES wf_tasks (company_id, id),
    -- the spreadsheet rules the database itself can hold
    CONSTRAINT ck_wf_tasks_self_review CHECK (reviewer_id <> assignee_id),
    CONSTRAINT ck_wf_tasks_self_approval CHECK (approver_id IS NULL OR approver_id <> assignee_id),
    CONSTRAINT ck_wf_tasks_self_dependency CHECK (depends_on_id IS NULL OR depends_on_id <> id),
    CONSTRAINT ck_wf_tasks_dates CHECK (deadline >= start_date),
    CONSTRAINT ck_wf_tasks_blocked CHECK ((status = 'BLOCKED') = (blocked_kind IS NOT NULL)
        AND (status <> 'BLOCKED' OR blocked_reason IS NOT NULL)
        AND (blocked_kind IS DISTINCT FROM 'TASK' OR depends_on_id IS NOT NULL)),
    CONSTRAINT ck_wf_tasks_output CHECK (status NOT IN ('QC_PENDING', 'APPROVED', 'DONE') OR output_link IS NOT NULL),
    CONSTRAINT ck_wf_tasks_passed CHECK (status NOT IN ('APPROVED', 'DONE') OR (qc_result = 'PASS' AND approver_id IS NOT NULL)),
    CONSTRAINT ck_wf_tasks_done CHECK ((status = 'DONE') = (completed_on IS NOT NULL))
);
CREATE INDEX ix_wf_tasks_board ON wf_tasks (company_id, status, deadline);
CREATE INDEX ix_wf_tasks_product ON wf_tasks (company_id, product_id);
CREATE INDEX ix_wf_tasks_dependency ON wf_tasks (depends_on_id);

-- Append-only evidence of every check (F27).
CREATE TABLE wf_qc_logs (
    id           uuid PRIMARY KEY,
    company_id   uuid         NOT NULL,
    number       varchar(30)  NOT NULL,
    task_id      uuid         NOT NULL,
    level        varchar(20)  NOT NULL CHECK (level IN ('SELF_QC', 'LEADER_QC', 'APPROVAL', 'RECEIVER_ACCEPTANCE')),
    attempt      integer      NOT NULL,
    version_ref  varchar(20)  NOT NULL CHECK (version_ref LIKE 'V%'),
    performer_id uuid         NOT NULL REFERENCES users (id),
    reviewer_id  uuid         NOT NULL REFERENCES users (id),
    checklist    varchar(200),
    critical     integer      NOT NULL CHECK (critical >= 0),
    major        integer      NOT NULL CHECK (major >= 0),
    minor        integer      NOT NULL CHECK (minor >= 0),
    result       varchar(20)  NOT NULL CHECK (result IN ('PASS', 'PASS_WITH_MINOR', 'FAIL')),
    decision     varchar(20)  CHECK (decision IN ('APPROVED', 'REVISION_REQUIRED', 'ON_HOLD', 'REJECTED')),
    comments     varchar(2000),
    evidence     varchar(1000),
    created_at   timestamptz  NOT NULL,
    CONSTRAINT ux_wf_qc_logs_number UNIQUE (company_id, number),
    CONSTRAINT fk_wf_qc_logs_task FOREIGN KEY (company_id, task_id) REFERENCES wf_tasks (company_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_wf_qc_result CHECK (result = CASE WHEN critical + major > 0 THEN 'FAIL' WHEN minor > 0 THEN 'PASS_WITH_MINOR' ELSE 'PASS' END),
    CONSTRAINT ck_wf_qc_independent CHECK (level = 'SELF_QC' OR reviewer_id <> performer_id),
    CONSTRAINT ck_wf_qc_approved_clean CHECK (decision IS DISTINCT FROM 'APPROVED' OR critical + major = 0),
    CONSTRAINT ck_wf_qc_decision CHECK ((level IN ('APPROVAL', 'RECEIVER_ACCEPTANCE')) = (decision IS NOT NULL)),
    CONSTRAINT ck_wf_qc_fail_comment CHECK (result <> 'FAIL' OR comments IS NOT NULL)
);
CREATE INDEX ix_wf_qc_logs_task ON wf_qc_logs (task_id, created_at);

CREATE FUNCTION wf_qc_logs_immutable() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'wf_qc_logs is append-only';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_wf_qc_logs_immutable BEFORE UPDATE ON wf_qc_logs
    FOR EACH ROW EXECUTE FUNCTION wf_qc_logs_immutable();

-- ---------------------------------------------------------------- permissions & roles
INSERT INTO permissions (code, module, resource, action, description) VALUES
    ('workflow:read',   'workflow', 'workflow', 'read',   'Xem sản phẩm, bảng việc và nhật ký QC của quy trình vận hành'),
    ('workflow:update', 'workflow', 'workflow', 'update', 'Làm việc được giao, cập nhật C2, QC và duyệt theo vai trò trong đội'),
    ('workflow:manage', 'workflow', 'workflow', 'manage', 'Giao việc, tạo sản phẩm, cấu hình đội vận hành');

INSERT INTO roles (id, company_id, code, name, description, system_role, version, created_at, updated_at)
SELECT gen_random_uuid(), c.id, v.code, v.name, v.description, true, 0, now(), now()
FROM companies c CROSS JOIN (VALUES
    ('OPERATIONS_MANAGER', 'Quản lý vận hành', 'Giao việc, điều phối sản phẩm từ R&D đến Ads, QC và duyệt'),
    ('OPERATIONS_STAFF', 'Nhân viên vận hành', 'R&D, Content, Thiết kế, Web, Ads: làm việc được giao')
) AS v (code, name, description)
WHERE NOT EXISTS (SELECT 1 FROM roles r WHERE r.company_id = c.id AND r.code = v.code);

INSERT INTO role_permissions (role_id, permission_code)
SELECT r.id, p.code FROM roles r CROSS JOIN permissions p WHERE r.code = 'OWNER' AND r.system_role
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_code)
SELECT r.id, g.permission FROM roles r JOIN (VALUES
    ('CEO', 'workflow:manage'), ('AUDITOR', 'workflow:read'),
    ('OPERATIONS_MANAGER', 'company:read'), ('OPERATIONS_MANAGER', 'dashboard:read'), ('OPERATIONS_MANAGER', 'department:read'),
    ('OPERATIONS_MANAGER', 'position:read'), ('OPERATIONS_MANAGER', 'member:read'), ('OPERATIONS_MANAGER', 'workflow:manage'),
    ('OPERATIONS_MANAGER', 'product:read'), ('OPERATIONS_MANAGER', 'order:read'), ('OPERATIONS_MANAGER', 'fulfillment:read'),
    ('OPERATIONS_STAFF', 'company:read'), ('OPERATIONS_STAFF', 'dashboard:read'), ('OPERATIONS_STAFF', 'department:read'),
    ('OPERATIONS_STAFF', 'position:read'), ('OPERATIONS_STAFF', 'product:read'), ('OPERATIONS_STAFF', 'workflow:read'),
    ('OPERATIONS_STAFF', 'workflow:update')
) AS g (role_code, permission) ON g.role_code = r.code
WHERE r.system_role
ON CONFLICT DO NOTHING;
