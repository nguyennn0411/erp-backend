-- Projects module: projects, project members (project-level roles) and milestones.

CREATE TABLE projects (
    id            uuid PRIMARY KEY,
    company_id    uuid          NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    code          varchar(20)   NOT NULL CHECK (code ~ '^[A-Z][A-Z0-9]{1,19}$'),
    name          varchar(200)  NOT NULL,
    description   varchar(5000),
    status        varchar(20)   NOT NULL CHECK (status IN ('PLANNING', 'ACTIVE', 'ON_HOLD', 'COMPLETED', 'CANCELLED')),
    priority      varchar(10)   NOT NULL CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT')),
    start_date    date,
    due_date      date,
    department_id uuid,
    owner_user_id uuid          NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    task_seq      integer       NOT NULL DEFAULT 0,
    task_total    integer       NOT NULL DEFAULT 0,
    task_done     integer       NOT NULL DEFAULT 0,
    version       bigint        NOT NULL DEFAULT 0,
    created_at    timestamptz   NOT NULL,
    updated_at    timestamptz   NOT NULL,
    CONSTRAINT ux_projects_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_projects_department FOREIGN KEY (company_id, department_id) REFERENCES departments (company_id, id) ON DELETE SET NULL (department_id),
    CONSTRAINT ck_projects_dates CHECK (due_date IS NULL OR start_date IS NULL OR due_date >= start_date)
);

CREATE UNIQUE INDEX ux_projects_company_code ON projects (company_id, code);
CREATE INDEX ix_projects_status ON projects (company_id, status);

CREATE TABLE project_members (
    id         uuid PRIMARY KEY,
    company_id uuid        NOT NULL,
    project_id uuid        NOT NULL,
    user_id    uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role       varchar(20) NOT NULL CHECK (role IN ('MANAGER', 'MEMBER', 'VIEWER')),
    added_by   uuid REFERENCES users (id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL,
    CONSTRAINT fk_project_members_project FOREIGN KEY (company_id, project_id) REFERENCES projects (company_id, id) ON DELETE CASCADE,
    CONSTRAINT ux_project_members UNIQUE (project_id, user_id)
);

CREATE INDEX ix_project_members_user ON project_members (company_id, user_id);

CREATE TABLE project_milestones (
    id           uuid PRIMARY KEY,
    company_id   uuid          NOT NULL,
    project_id   uuid          NOT NULL,
    name         varchar(200)  NOT NULL,
    description  varchar(2000),
    due_date     date          NOT NULL,
    status       varchar(20)   NOT NULL CHECK (status IN ('OPEN', 'DONE')),
    completed_at timestamptz,
    version      bigint        NOT NULL DEFAULT 0,
    created_at   timestamptz   NOT NULL,
    updated_at   timestamptz   NOT NULL,
    CONSTRAINT fk_milestones_project FOREIGN KEY (company_id, project_id) REFERENCES projects (company_id, id) ON DELETE CASCADE
);

CREATE INDEX ix_milestones_project ON project_milestones (project_id, due_date);
