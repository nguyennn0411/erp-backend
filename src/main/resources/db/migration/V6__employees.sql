-- Employees module: HR profiles. Employees are separate from user accounts; an employee MAY be linked to
-- a company member (user) for self-service. Salary data does NOT live here (payroll module, own permissions).
-- National id and bank account number are encrypted by the application (AES-256-GCM, "v1:" prefix).

CREATE TABLE employees (
    id                      uuid PRIMARY KEY,
    company_id              uuid          NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    code                    varchar(50)   NOT NULL,
    full_name               varchar(200)  NOT NULL,
    work_email              varchar(320),
    work_phone              varchar(50),
    user_id                 uuid REFERENCES users (id) ON DELETE SET NULL,
    department_id           uuid,
    position_id             uuid,
    branch_id               uuid,
    manager_id              uuid,
    employment_type         varchar(20)   NOT NULL DEFAULT 'FULL_TIME'
        CHECK (employment_type IN ('FULL_TIME', 'PART_TIME', 'CONTRACT', 'INTERN')),
    status                  varchar(20)   NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('PROBATION', 'ACTIVE', 'ON_LEAVE', 'TERMINATED')),
    hire_date               date          NOT NULL,
    termination_date        date,
    -- private (sensitive) profile
    gender                  varchar(10) CHECK (gender IN ('MALE', 'FEMALE', 'OTHER')),
    date_of_birth           date,
    personal_email          varchar(320),
    personal_phone          varchar(50),
    address                 varchar(500),
    national_id_enc         varchar(512),
    bank_name               varchar(200),
    bank_account_enc        varchar(512),
    emergency_contact_name  varchar(200),
    emergency_contact_phone varchar(50),
    version                 bigint        NOT NULL DEFAULT 0,
    created_at              timestamptz   NOT NULL,
    updated_at              timestamptz   NOT NULL,
    CONSTRAINT ux_employees_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_employees_department FOREIGN KEY (company_id, department_id) REFERENCES departments (company_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_employees_position FOREIGN KEY (company_id, position_id) REFERENCES positions (company_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_employees_branch FOREIGN KEY (company_id, branch_id) REFERENCES branches (company_id, id) ON DELETE SET NULL (branch_id),
    CONSTRAINT fk_employees_manager FOREIGN KEY (company_id, manager_id) REFERENCES employees (company_id, id) ON DELETE SET NULL (manager_id),
    CONSTRAINT ck_employees_manager_not_self CHECK (manager_id IS NULL OR manager_id <> id),
    CONSTRAINT ck_employees_termination CHECK (termination_date IS NULL OR termination_date >= hire_date),
    CONSTRAINT ck_employees_terminated_date CHECK (status <> 'TERMINATED' OR termination_date IS NOT NULL)
);

CREATE UNIQUE INDEX ux_employees_company_code ON employees (company_id, lower(code));
CREATE UNIQUE INDEX ux_employees_company_user ON employees (company_id, user_id) WHERE user_id IS NOT NULL;
CREATE INDEX ix_employees_department ON employees (company_id, department_id);
CREATE INDEX ix_employees_status ON employees (company_id, status);
CREATE INDEX ix_employees_name ON employees (company_id, lower(full_name));
