-- KPI module: per-employee goals for a period with weighted scoring and an append-only progress history.

CREATE TABLE kpi_goals (
    id          uuid PRIMARY KEY,
    company_id  uuid           NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    employee_id uuid           NOT NULL,
    period      varchar(7)     NOT NULL CHECK (period ~ '^[0-9]{4}(-(Q[1-4]|0[1-9]|1[0-2]))?$'),
    title       varchar(300)   NOT NULL,
    description varchar(2000),
    unit        varchar(30),
    target      numeric(19, 4) NOT NULL CHECK (target > 0),
    actual      numeric(19, 4) NOT NULL DEFAULT 0 CHECK (actual >= 0),
    weight      numeric(5, 2)  NOT NULL CHECK (weight > 0 AND weight <= 100),
    direction   varchar(20)    NOT NULL CHECK (direction IN ('HIGHER_IS_BETTER', 'LOWER_IS_BETTER')),
    status      varchar(20)    NOT NULL CHECK (status IN ('DRAFT', 'ACTIVE', 'COMPLETED', 'CANCELLED')),
    created_by  uuid REFERENCES users (id) ON DELETE SET NULL,
    version     bigint         NOT NULL DEFAULT 0,
    created_at  timestamptz    NOT NULL,
    updated_at  timestamptz    NOT NULL,
    CONSTRAINT ux_kpi_goals_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_kpi_goals_employee FOREIGN KEY (company_id, employee_id) REFERENCES employees (company_id, id) ON DELETE RESTRICT
);

CREATE INDEX ix_kpi_goals_period ON kpi_goals (company_id, period, employee_id);

CREATE TABLE kpi_check_ins (
    id         uuid PRIMARY KEY,
    company_id uuid           NOT NULL,
    goal_id    uuid           NOT NULL,
    value      numeric(19, 4) NOT NULL CHECK (value >= 0),
    note       varchar(1000),
    created_by uuid REFERENCES users (id) ON DELETE SET NULL,
    created_at timestamptz    NOT NULL,
    CONSTRAINT fk_kpi_check_ins_goal FOREIGN KEY (company_id, goal_id) REFERENCES kpi_goals (company_id, id) ON DELETE CASCADE
);

CREATE INDEX ix_kpi_check_ins_goal ON kpi_check_ins (goal_id, created_at);
