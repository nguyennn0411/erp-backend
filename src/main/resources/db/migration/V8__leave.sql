-- Leave module: leave types (with optional annual quota) and leave requests with approval.

CREATE TABLE leave_types (
    id           uuid PRIMARY KEY,
    company_id   uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    code         varchar(50)  NOT NULL,
    name         varchar(200) NOT NULL,
    paid         boolean      NOT NULL,
    annual_quota numeric(5, 1) CHECK (annual_quota IS NULL OR annual_quota >= 0),
    status       varchar(20)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'INACTIVE')),
    version      bigint       NOT NULL DEFAULT 0,
    created_at   timestamptz  NOT NULL,
    updated_at   timestamptz  NOT NULL,
    CONSTRAINT ux_leave_types_company_id UNIQUE (company_id, id)
);

CREATE UNIQUE INDEX ux_leave_types_company_code ON leave_types (company_id, lower(code));

CREATE TABLE leave_requests (
    id            uuid PRIMARY KEY,
    company_id    uuid          NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    employee_id   uuid          NOT NULL,
    leave_type_id uuid          NOT NULL,
    start_date    date          NOT NULL,
    end_date      date          NOT NULL,
    half_day      boolean       NOT NULL DEFAULT false,
    days          numeric(5, 1) NOT NULL CHECK (days > 0),
    reason        varchar(1000),
    status        varchar(20)   NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
    requested_by  uuid REFERENCES users (id) ON DELETE SET NULL,
    decided_by    uuid REFERENCES users (id) ON DELETE SET NULL,
    decided_at    timestamptz,
    decision_note varchar(1000),
    version       bigint        NOT NULL DEFAULT 0,
    created_at    timestamptz   NOT NULL,
    updated_at    timestamptz   NOT NULL,
    CONSTRAINT fk_leave_requests_employee FOREIGN KEY (company_id, employee_id) REFERENCES employees (company_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_leave_requests_type FOREIGN KEY (company_id, leave_type_id) REFERENCES leave_types (company_id, id) ON DELETE RESTRICT,
    CONSTRAINT ck_leave_requests_dates CHECK (end_date >= start_date),
    CONSTRAINT ck_leave_requests_half_day CHECK (NOT half_day OR start_date = end_date)
);

CREATE INDEX ix_leave_requests_status ON leave_requests (company_id, status);
CREATE INDEX ix_leave_requests_employee ON leave_requests (company_id, employee_id, start_date);

-- Default leave types for companies that already exist (new companies are provisioned by the application).
INSERT INTO leave_types (id, company_id, code, name, paid, annual_quota, status, version, created_at, updated_at)
SELECT gen_random_uuid(), c.id, t.code, t.name, t.paid, t.quota, 'ACTIVE', 0, now(), now()
FROM companies c
CROSS JOIN (VALUES ('ANNUAL', 'Nghỉ phép năm', true, 12.0),
                   ('SICK', 'Nghỉ ốm (BHXH chi trả)', false, NULL),
                   ('UNPAID', 'Nghỉ không lương', false, NULL)) AS t (code, name, paid, quota);
