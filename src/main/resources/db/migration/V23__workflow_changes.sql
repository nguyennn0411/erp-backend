-- Changes to data other departments already use (SYS-05 step 9): one line per department using it; approving the change
-- creates a REPAIR task for every affected one.

CREATE TABLE wf_changes (
    id                uuid PRIMARY KEY,
    company_id        uuid          NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    number            varchar(30)   NOT NULL,
    product_id        uuid          NOT NULL REFERENCES wf_products (id) ON DELETE CASCADE,
    source_department varchar(10)   NOT NULL,
    kind              varchar(10)   NOT NULL CHECK (kind IN ('PRICE', 'SKU', 'SPEC', 'IMAGE', 'CONTENT')),
    description       varchar(1000) NOT NULL,
    old_value         varchar(500)  NOT NULL,
    new_value         varchar(500)  NOT NULL,
    effective_date    date          NOT NULL,
    version_ref       varchar(50)   NOT NULL,
    link              varchar(1000),
    live_impact       boolean       NOT NULL,
    status            varchar(10)   NOT NULL CHECK (status IN ('PROPOSED', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    author_id         uuid          NOT NULL REFERENCES users (id),
    decided_by        uuid          REFERENCES users (id),
    decided_at        timestamptz,
    decision_note     varchar(1000),
    version           bigint        NOT NULL DEFAULT 0,
    created_at        timestamptz   NOT NULL,
    updated_at        timestamptz   NOT NULL,
    CONSTRAINT ux_wf_changes_number UNIQUE (company_id, number),
    CONSTRAINT ck_wf_changes_independent CHECK (status NOT IN ('APPROVED', 'REJECTED') OR (decided_by IS NOT NULL AND decided_at IS NOT NULL AND decided_by <> author_id))
);
CREATE INDEX ix_wf_changes_product ON wf_changes (product_id, status);

CREATE TABLE wf_change_parties (
    id          uuid PRIMARY KEY,
    change_id   uuid          NOT NULL REFERENCES wf_changes (id) ON DELETE CASCADE,
    department  varchar(10)   NOT NULL,
    impact      varchar(5)    NOT NULL CHECK (impact IN ('YES', 'CHECK', 'NO')),
    note        varchar(1000) NOT NULL,
    assignee_id uuid          REFERENCES users (id),
    deadline    date,
    task_id     uuid          REFERENCES wf_tasks (id) ON DELETE SET NULL,
    version     bigint        NOT NULL DEFAULT 0,
    created_at  timestamptz   NOT NULL,
    updated_at  timestamptz   NOT NULL,
    CONSTRAINT ux_wf_change_parties UNIQUE (change_id, department),
    CONSTRAINT ck_wf_change_parties_work CHECK (impact = 'NO' OR (assignee_id IS NOT NULL AND deadline IS NOT NULL))
);
CREATE INDEX ix_wf_change_parties_task ON wf_change_parties (task_id);
