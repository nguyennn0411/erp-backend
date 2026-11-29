-- Organization module: departments (tree) and positions.
-- Tenant isolation pattern used from this migration on: every tenant table has UNIQUE (company_id, id) and
-- child tables reference (company_id, <parent>_id), so the database itself rejects cross-company references.

ALTER TABLE branches ADD CONSTRAINT ux_branches_company_id UNIQUE (company_id, id);

CREATE TABLE departments (
    id              uuid PRIMARY KEY,
    company_id      uuid          NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    parent_id       uuid,
    branch_id       uuid,
    code            varchar(50)   NOT NULL,
    name            varchar(200)  NOT NULL,
    description     varchar(1000),
    manager_user_id uuid REFERENCES users (id) ON DELETE SET NULL,
    status          varchar(20)   NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'INACTIVE')),
    version         bigint        NOT NULL DEFAULT 0,
    created_at      timestamptz   NOT NULL,
    updated_at      timestamptz   NOT NULL,
    CONSTRAINT ux_departments_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_departments_parent FOREIGN KEY (company_id, parent_id) REFERENCES departments (company_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_departments_branch FOREIGN KEY (company_id, branch_id) REFERENCES branches (company_id, id) ON DELETE SET NULL (branch_id),
    CONSTRAINT ck_departments_parent_not_self CHECK (parent_id IS NULL OR parent_id <> id)
);

CREATE UNIQUE INDEX ux_departments_company_code ON departments (company_id, lower(code));
CREATE INDEX ix_departments_parent ON departments (company_id, parent_id);

CREATE TABLE positions (
    id            uuid PRIMARY KEY,
    company_id    uuid          NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    department_id uuid,
    code          varchar(50)   NOT NULL,
    name          varchar(200)  NOT NULL,
    level         smallint CHECK (level BETWEEN 1 AND 20),
    description   varchar(1000),
    status        varchar(20)   NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'INACTIVE')),
    version       bigint        NOT NULL DEFAULT 0,
    created_at    timestamptz   NOT NULL,
    updated_at    timestamptz   NOT NULL,
    CONSTRAINT ux_positions_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_positions_department FOREIGN KEY (company_id, department_id) REFERENCES departments (company_id, id) ON DELETE SET NULL (department_id)
);

CREATE UNIQUE INDEX ux_positions_company_code ON positions (company_id, lower(code));
