-- Tasks module: tasks (with subtasks), multi-assignee, checklist, comments, dependencies, activity history.
-- Attachments need object storage (Phase 6 documents) and are intentionally not part of this migration.

CREATE TABLE tasks (
    id             uuid PRIMARY KEY,
    company_id     uuid          NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    project_id     uuid          NOT NULL,
    parent_id      uuid,
    number         integer       NOT NULL,
    title          varchar(300)  NOT NULL,
    description    varchar(20000),
    status         varchar(20)   NOT NULL CHECK (status IN ('TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE', 'CANCELLED')),
    priority       varchar(10)   NOT NULL CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT')),
    start_date     date,
    due_date       date,
    estimate_hours numeric(6, 2) CHECK (estimate_hours IS NULL OR estimate_hours >= 0),
    position       integer       NOT NULL DEFAULT 0,
    created_by     uuid REFERENCES users (id) ON DELETE SET NULL,
    completed_at   timestamptz,
    version        bigint        NOT NULL DEFAULT 0,
    created_at     timestamptz   NOT NULL,
    updated_at     timestamptz   NOT NULL,
    CONSTRAINT ux_tasks_company_id UNIQUE (company_id, id),
    CONSTRAINT ux_tasks_project_number UNIQUE (project_id, number),
    CONSTRAINT fk_tasks_project FOREIGN KEY (company_id, project_id) REFERENCES projects (company_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_tasks_parent FOREIGN KEY (company_id, parent_id) REFERENCES tasks (company_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_tasks_parent_not_self CHECK (parent_id IS NULL OR parent_id <> id),
    CONSTRAINT ck_tasks_dates CHECK (due_date IS NULL OR start_date IS NULL OR due_date >= start_date)
);

CREATE INDEX ix_tasks_board ON tasks (project_id, status, position);
CREATE INDEX ix_tasks_parent ON tasks (parent_id) WHERE parent_id IS NOT NULL;
CREATE INDEX ix_tasks_due ON tasks (company_id, due_date) WHERE status NOT IN ('DONE', 'CANCELLED');

CREATE TABLE task_assignments (
    company_id  uuid        NOT NULL,
    task_id     uuid        NOT NULL,
    user_id     uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    assigned_by uuid REFERENCES users (id) ON DELETE SET NULL,
    assigned_at timestamptz NOT NULL,
    PRIMARY KEY (task_id, user_id),
    CONSTRAINT fk_task_assignments_task FOREIGN KEY (company_id, task_id) REFERENCES tasks (company_id, id) ON DELETE CASCADE
);

CREATE INDEX ix_task_assignments_user ON task_assignments (company_id, user_id);

CREATE TABLE task_checklist_items (
    id         uuid PRIMARY KEY,
    company_id uuid         NOT NULL,
    task_id    uuid         NOT NULL,
    content    varchar(500) NOT NULL,
    done       boolean      NOT NULL DEFAULT false,
    position   integer      NOT NULL,
    version    bigint       NOT NULL DEFAULT 0,
    created_at timestamptz  NOT NULL,
    updated_at timestamptz  NOT NULL,
    CONSTRAINT fk_checklist_task FOREIGN KEY (company_id, task_id) REFERENCES tasks (company_id, id) ON DELETE CASCADE
);

CREATE INDEX ix_checklist_task ON task_checklist_items (task_id, position);

CREATE TABLE task_comments (
    id         uuid PRIMARY KEY,
    company_id uuid          NOT NULL,
    task_id    uuid          NOT NULL,
    author_id  uuid REFERENCES users (id) ON DELETE SET NULL,
    body       varchar(5000) NOT NULL,
    edited     boolean       NOT NULL DEFAULT false,
    version    bigint        NOT NULL DEFAULT 0,
    created_at timestamptz   NOT NULL,
    updated_at timestamptz   NOT NULL,
    CONSTRAINT fk_comments_task FOREIGN KEY (company_id, task_id) REFERENCES tasks (company_id, id) ON DELETE CASCADE
);

CREATE INDEX ix_comments_task ON task_comments (task_id, created_at);

CREATE TABLE task_dependencies (
    company_id    uuid        NOT NULL,
    task_id       uuid        NOT NULL,
    depends_on_id uuid        NOT NULL,
    created_at    timestamptz NOT NULL,
    PRIMARY KEY (task_id, depends_on_id),
    CONSTRAINT fk_dependencies_task FOREIGN KEY (company_id, task_id) REFERENCES tasks (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_dependencies_depends_on FOREIGN KEY (company_id, depends_on_id) REFERENCES tasks (company_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_dependencies_not_self CHECK (task_id <> depends_on_id)
);

CREATE INDEX ix_dependencies_depends_on ON task_dependencies (depends_on_id);

CREATE TABLE task_activities (
    id         uuid PRIMARY KEY,
    company_id uuid        NOT NULL,
    task_id    uuid        NOT NULL,
    actor_id   uuid REFERENCES users (id) ON DELETE SET NULL,
    type       varchar(40) NOT NULL,
    details    jsonb       NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL,
    CONSTRAINT fk_activities_task FOREIGN KEY (company_id, task_id) REFERENCES tasks (company_id, id) ON DELETE CASCADE
);

CREATE INDEX ix_activities_task ON task_activities (task_id, created_at);
