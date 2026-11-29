-- Payroll module: salary data is isolated here and protected by payroll:* permissions only.
-- Money: numeric(19,2) + BigDecimal in the application; never floating point.

CREATE TABLE payroll_policies (
    id                      uuid PRIMARY KEY,
    company_id              uuid           NOT NULL UNIQUE REFERENCES companies (id) ON DELETE CASCADE,
    employee_insurance_rate numeric(6, 4)  NOT NULL CHECK (employee_insurance_rate >= 0 AND employee_insurance_rate < 1),
    insurance_salary_cap    numeric(19, 2) CHECK (insurance_salary_cap IS NULL OR insurance_salary_cap > 0),
    personal_deduction      numeric(19, 2) NOT NULL CHECK (personal_deduction >= 0),
    dependent_deduction     numeric(19, 2) NOT NULL CHECK (dependent_deduction >= 0),
    tax_brackets            jsonb          NOT NULL,
    version                 bigint         NOT NULL DEFAULT 0,
    created_at              timestamptz    NOT NULL,
    updated_at              timestamptz    NOT NULL
);

CREATE TABLE employee_compensations (
    id                    uuid PRIMARY KEY,
    company_id            uuid           NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    employee_id           uuid           NOT NULL,
    base_salary           numeric(19, 2) NOT NULL CHECK (base_salary >= 0),
    allowance             numeric(19, 2) NOT NULL DEFAULT 0 CHECK (allowance >= 0),
    non_taxable_allowance numeric(19, 2) NOT NULL DEFAULT 0 CHECK (non_taxable_allowance >= 0),
    insurance_salary      numeric(19, 2) CHECK (insurance_salary IS NULL OR insurance_salary >= 0),
    dependents            smallint       NOT NULL DEFAULT 0 CHECK (dependents BETWEEN 0 AND 20),
    effective_from        date           NOT NULL,
    version               bigint         NOT NULL DEFAULT 0,
    created_at            timestamptz    NOT NULL,
    updated_at            timestamptz    NOT NULL,
    CONSTRAINT fk_compensation_employee FOREIGN KEY (company_id, employee_id) REFERENCES employees (company_id, id) ON DELETE RESTRICT,
    CONSTRAINT ux_compensation_employee UNIQUE (company_id, employee_id)
);

CREATE TABLE payroll_runs (
    id               uuid PRIMARY KEY,
    company_id       uuid           NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    name             varchar(200)   NOT NULL,
    period_start     date           NOT NULL,
    period_end       date           NOT NULL,
    status           varchar(20)    NOT NULL CHECK (status IN ('DRAFT', 'SUBMITTED', 'APPROVED', 'PAID')),
    paid_days_source varchar(20)    NOT NULL CHECK (paid_days_source IN ('FULL', 'ATTENDANCE')),
    currency         varchar(3)     NOT NULL,
    standard_days    numeric(5, 1)  NOT NULL,
    total_gross      numeric(19, 2) NOT NULL DEFAULT 0,
    total_insurance  numeric(19, 2) NOT NULL DEFAULT 0,
    total_tax        numeric(19, 2) NOT NULL DEFAULT 0,
    total_net        numeric(19, 2) NOT NULL DEFAULT 0,
    employee_count   integer        NOT NULL DEFAULT 0,
    created_by       uuid REFERENCES users (id) ON DELETE SET NULL,
    submitted_by     uuid REFERENCES users (id) ON DELETE SET NULL,
    submitted_at     timestamptz,
    approved_by      uuid REFERENCES users (id) ON DELETE SET NULL,
    approved_at      timestamptz,
    paid_at          timestamptz,
    rejection_note   varchar(1000),
    version          bigint         NOT NULL DEFAULT 0,
    created_at       timestamptz    NOT NULL,
    updated_at       timestamptz    NOT NULL,
    CONSTRAINT ux_payroll_runs_company_id UNIQUE (company_id, id),
    CONSTRAINT ux_payroll_runs_period UNIQUE (company_id, period_start, period_end),
    CONSTRAINT ck_payroll_runs_period CHECK (period_end >= period_start)
);

CREATE TABLE payroll_lines (
    id                    uuid PRIMARY KEY,
    company_id            uuid           NOT NULL,
    run_id                uuid           NOT NULL,
    employee_id           uuid           NOT NULL,
    employee_code         varchar(50)    NOT NULL,
    employee_name         varchar(200)   NOT NULL,
    base_salary           numeric(19, 2) NOT NULL,
    allowance             numeric(19, 2) NOT NULL,
    non_taxable_allowance numeric(19, 2) NOT NULL,
    standard_days         numeric(5, 1)  NOT NULL,
    paid_days             numeric(5, 1)  NOT NULL CHECK (paid_days >= 0),
    earned_base           numeric(19, 2) NOT NULL,
    bonus                 numeric(19, 2) NOT NULL DEFAULT 0 CHECK (bonus >= 0),
    other_deduction       numeric(19, 2) NOT NULL DEFAULT 0 CHECK (other_deduction >= 0),
    gross                 numeric(19, 2) NOT NULL,
    insurance_base        numeric(19, 2) NOT NULL,
    insurance             numeric(19, 2) NOT NULL,
    dependents            smallint       NOT NULL,
    taxable_income        numeric(19, 2) NOT NULL,
    income_tax            numeric(19, 2) NOT NULL,
    net                   numeric(19, 2) NOT NULL,
    note                  varchar(500),
    version               bigint         NOT NULL DEFAULT 0,
    created_at            timestamptz    NOT NULL,
    updated_at            timestamptz    NOT NULL,
    CONSTRAINT fk_payroll_lines_run FOREIGN KEY (company_id, run_id) REFERENCES payroll_runs (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_payroll_lines_employee FOREIGN KEY (company_id, employee_id) REFERENCES employees (company_id, id) ON DELETE RESTRICT,
    CONSTRAINT ux_payroll_lines_employee UNIQUE (run_id, employee_id)
);

CREATE INDEX ix_payroll_lines_employee ON payroll_lines (company_id, employee_id);
