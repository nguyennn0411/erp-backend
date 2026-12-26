-- Which overrun of an SLA people were already told about. "since" is when that clock began, so another round of the same task counts anew.
CREATE TABLE wf_sla_alerts (
    company_id uuid        NOT NULL,
    task_id    uuid        NOT NULL,
    metric     varchar(10) NOT NULL,
    since      timestamptz NOT NULL,
    alerted_at timestamptz NOT NULL,
    PRIMARY KEY (task_id, metric, since),
    CONSTRAINT fk_wf_sla_alerts_task FOREIGN KEY (company_id, task_id) REFERENCES wf_tasks (company_id, id) ON DELETE CASCADE
);
