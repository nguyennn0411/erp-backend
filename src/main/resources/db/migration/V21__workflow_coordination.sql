-- Operations workflow, stage 2: hand-offs between departments (SYS-05, H01–H12), issues and repair (F28 / SYS-04)
-- and the C3 Go-Live gate (F27 tabs 05 / 06, SYS-06).

CREATE TABLE wf_handoffs (
    id              uuid PRIMARY KEY,
    company_id      uuid          NOT NULL,
    number          varchar(30)   NOT NULL,
    task_id         uuid          NOT NULL,
    code            varchar(3)    NOT NULL CHECK (code ~ '^H(0[1-9]|1[0-2])$'),
    from_department varchar(10)   NOT NULL,
    to_department   varchar(10)   NOT NULL,
    sender_id       uuid          NOT NULL REFERENCES users (id),
    receiver_id     uuid          NOT NULL REFERENCES users (id),
    attempt         integer       NOT NULL CHECK (attempt > 0),
    version_ref     varchar(20)   NOT NULL,
    link            varchar(1000) NOT NULL,
    quantity        varchar(300)  NOT NULL,
    limitations     varchar(1000) NOT NULL,
    due_date        date          NOT NULL,
    status          varchar(12)   NOT NULL CHECK (status IN ('SENT', 'ACCEPTED', 'RETURNED', 'SUPERSEDED', 'WITHDRAWN')),
    comments        varchar(2000),
    qc_log_id       uuid          REFERENCES wf_qc_logs (id),
    sent_at         timestamptz   NOT NULL,
    decided_at      timestamptz,
    version         bigint        NOT NULL DEFAULT 0,
    created_at      timestamptz   NOT NULL,
    updated_at      timestamptz   NOT NULL,
    CONSTRAINT ux_wf_handoffs_number UNIQUE (company_id, number),
    CONSTRAINT ux_wf_handoffs_attempt UNIQUE (task_id, code, to_department, attempt),
    CONSTRAINT fk_wf_handoffs_task FOREIGN KEY (company_id, task_id) REFERENCES wf_tasks (company_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_wf_handoffs_people CHECK (sender_id <> receiver_id),
    CONSTRAINT ck_wf_handoffs_departments CHECK (from_department <> to_department),
    -- accepted / returned always has the F27 RECEIVER_ACCEPTANCE record behind it
    CONSTRAINT ck_wf_handoffs_evidence CHECK (status NOT IN ('ACCEPTED', 'RETURNED') OR (qc_log_id IS NOT NULL AND decided_at IS NOT NULL))
);
CREATE UNIQUE INDEX ux_wf_handoffs_open ON wf_handoffs (task_id, code, to_department) WHERE status = 'SENT';
CREATE INDEX ix_wf_handoffs_board ON wf_handoffs (company_id, status, due_date);

CREATE TABLE wf_issues (
    id             uuid PRIMARY KEY,
    company_id     uuid          NOT NULL,
    number         varchar(30)   NOT NULL,
    task_id        uuid          NOT NULL,
    handoff_id     uuid          REFERENCES wf_handoffs (id) ON DELETE SET NULL,
    qc_log_id      uuid          REFERENCES wf_qc_logs (id) ON DELETE SET NULL,
    asset          varchar(300),
    detected_at    varchar(20)   NOT NULL CHECK (detected_at IN ('SELF_QC', 'AI_QC', 'LEADER_QC', 'APPROVAL', 'HANDOFF', 'POST_LAUNCH')),
    detected_by    uuid          NOT NULL REFERENCES users (id),
    detected_on    date          NOT NULL,
    error_code     varchar(30)   NOT NULL,
    severity       varchar(10)   NOT NULL CHECK (severity IN ('CRITICAL', 'MAJOR', 'MINOR')),
    description    varchar(2000) NOT NULL,
    root_cause     varchar(2000),
    repair_action  varchar(2000),
    owner_id       uuid          NOT NULL REFERENCES users (id),
    due_date       date          NOT NULL,
    escalation     varchar(10)   NOT NULL DEFAULT 'NONE' CHECK (escalation IN ('NONE', 'LEADER', 'DIRECTOR')),
    status         varchar(20)   NOT NULL CHECK (status IN ('OPEN', 'IN_REPAIR', 'READY_FOR_RECHECK', 'ESCALATED', 'CLOSED', 'WONT_FIX')),
    recheck_by     uuid          REFERENCES users (id),
    recheck_on     date,
    recheck_result varchar(4)    CHECK (recheck_result IN ('PASS', 'FAIL')),
    closed_on      date,
    note           varchar(2000),
    version        bigint        NOT NULL DEFAULT 0,
    created_at     timestamptz   NOT NULL,
    updated_at     timestamptz   NOT NULL,
    CONSTRAINT ux_wf_issues_number UNIQUE (company_id, number),
    CONSTRAINT fk_wf_issues_task FOREIGN KEY (company_id, task_id) REFERENCES wf_tasks (company_id, id) ON DELETE CASCADE,
    -- the F28 "Data Check" column
    CONSTRAINT ck_wf_issues_escalated CHECK (severity <> 'CRITICAL' OR escalation <> 'NONE'),
    CONSTRAINT ck_wf_issues_critical CHECK (severity <> 'CRITICAL' OR status <> 'WONT_FIX'),
    CONSTRAINT ck_wf_issues_due CHECK (due_date >= detected_on),
    CONSTRAINT ck_wf_issues_closed CHECK ((status IN ('CLOSED', 'WONT_FIX')) = (closed_on IS NOT NULL)),
    CONSTRAINT ck_wf_issues_rechecked CHECK (status <> 'CLOSED'
        OR (recheck_result = 'PASS' AND recheck_by IS NOT NULL AND recheck_by <> owner_id AND root_cause IS NOT NULL AND repair_action IS NOT NULL))
);
CREATE INDEX ix_wf_issues_board ON wf_issues (company_id, status, due_date);
CREATE INDEX ix_wf_issues_task ON wf_issues (task_id);

-- A missing row means PENDING.
CREATE TABLE wf_c3_items (
    id            uuid PRIMARY KEY,
    company_id    uuid        NOT NULL,
    product_id    uuid        NOT NULL,
    item_code     varchar(2)  NOT NULL CHECK (item_code IN ('M1', 'M2', 'M3', 'I1', 'I2', 'I3', 'I4', 'W1', 'W2', 'W3', 'W4', 'W5', 'W6',
                                                            'A1', 'A2', 'A3', 'A4', 'X1', 'X2')),
    status        varchar(10) NOT NULL CHECK (status IN ('PASS', 'FAIL', 'PENDING', 'NA')),
    evidence_form varchar(10),
    evidence      varchar(1000),
    note          varchar(1000),
    checked_by    uuid        REFERENCES users (id) ON DELETE SET NULL,
    checked_at    timestamptz NOT NULL,
    CONSTRAINT ux_wf_c3_items UNIQUE (product_id, item_code),
    CONSTRAINT fk_wf_c3_items_product FOREIGN KEY (company_id, product_id) REFERENCES wf_products (company_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_wf_c3_na CHECK (status <> 'NA' OR item_code IN ('W2', 'W4')),
    CONSTRAINT ck_wf_c3_evidence CHECK (status <> 'PASS' OR (evidence_form IS NOT NULL AND evidence IS NOT NULL)),
    CONSTRAINT ck_wf_c3_note CHECK (status NOT IN ('FAIL', 'NA') OR note IS NOT NULL)
);

-- web_eligible / ads_eligible now follow from the approvals and the decision; the flags set by hand in stage 1 have no C3 record.
UPDATE wf_products SET web_eligible = false, ads_eligible = false WHERE web_eligible;
ALTER TABLE wf_products
    DROP COLUMN c3_evidence,
    ADD COLUMN c3_prepared_by     uuid REFERENCES users (id) ON DELETE SET NULL,
    ADD COLUMN c3_prepared_at     timestamptz,
    ADD COLUMN web_approved_by    uuid REFERENCES users (id) ON DELETE SET NULL,
    ADD COLUMN web_approved_at    timestamptz,
    ADD COLUMN ads_approved_by    uuid REFERENCES users (id) ON DELETE SET NULL,
    ADD COLUMN ads_approved_at    timestamptz,
    ADD COLUMN launch_decision    varchar(10) CHECK (launch_decision IN ('GO', 'GO_ORGANIC', 'HOLD', 'NO_GO')),
    ADD COLUMN launch_reason      varchar(1000),
    ADD COLUMN launch_review_date date,
    ADD COLUMN launch_decided_by  uuid REFERENCES users (id) ON DELETE SET NULL,
    ADD COLUMN launch_decided_at  timestamptz,
    ADD CONSTRAINT ck_wf_products_launch CHECK (
        (launch_decision IS DISTINCT FROM 'GO' OR (web_approved_at IS NOT NULL AND ads_approved_at IS NOT NULL))
        AND (launch_decision IS DISTINCT FROM 'GO_ORGANIC' OR web_approved_at IS NOT NULL)
        AND (launch_decision IS DISTINCT FROM 'HOLD' OR launch_review_date IS NOT NULL)
        AND (launch_decision IS NULL OR launch_reason IS NOT NULL)),
    ADD CONSTRAINT ck_wf_products_web_flag CHECK (NOT web_eligible OR launch_decision IN ('GO', 'GO_ORGANIC')),
    ADD CONSTRAINT ck_wf_products_ads_flag CHECK (NOT ads_eligible OR launch_decision = 'GO');
