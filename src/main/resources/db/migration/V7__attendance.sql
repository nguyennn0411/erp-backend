-- Attendance module: company work schedule, public holidays and daily attendance records.

CREATE TABLE work_schedules (
    id                 uuid PRIMARY KEY,
    company_id         uuid        NOT NULL UNIQUE REFERENCES companies (id) ON DELETE CASCADE,
    work_start         time        NOT NULL,
    work_end           time        NOT NULL,
    late_grace_minutes smallint    NOT NULL DEFAULT 0 CHECK (late_grace_minutes BETWEEN 0 AND 240),
    work_days          varchar(30) NOT NULL,
    version            bigint      NOT NULL DEFAULT 0,
    created_at         timestamptz NOT NULL,
    updated_at         timestamptz NOT NULL,
    CONSTRAINT ck_work_schedule_hours CHECK (work_end > work_start)
);

CREATE TABLE holidays (
    id           uuid PRIMARY KEY,
    company_id   uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    holiday_date date         NOT NULL,
    name         varchar(200) NOT NULL,
    version      bigint       NOT NULL DEFAULT 0,
    created_at   timestamptz  NOT NULL,
    updated_at   timestamptz  NOT NULL,
    CONSTRAINT ux_holidays_company_date UNIQUE (company_id, holiday_date)
);

CREATE TABLE attendance_records (
    id             uuid PRIMARY KEY,
    company_id     uuid        NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    employee_id    uuid        NOT NULL,
    work_date      date        NOT NULL,
    check_in_at    timestamptz,
    check_out_at   timestamptz,
    status         varchar(20) NOT NULL CHECK (status IN ('PRESENT', 'LATE', 'ABSENT')),
    source         varchar(20) NOT NULL CHECK (source IN ('SELF', 'MANUAL')),
    worked_minutes integer CHECK (worked_minutes >= 0),
    note           varchar(500),
    updated_by     uuid REFERENCES users (id) ON DELETE SET NULL,
    version        bigint      NOT NULL DEFAULT 0,
    created_at     timestamptz NOT NULL,
    updated_at     timestamptz NOT NULL,
    CONSTRAINT fk_attendance_employee FOREIGN KEY (company_id, employee_id) REFERENCES employees (company_id, id) ON DELETE RESTRICT,
    CONSTRAINT ux_attendance_employee_date UNIQUE (company_id, employee_id, work_date),
    CONSTRAINT ck_attendance_times CHECK (check_out_at IS NULL OR (check_in_at IS NOT NULL AND check_out_at >= check_in_at))
);

CREATE INDEX ix_attendance_company_date ON attendance_records (company_id, work_date);
