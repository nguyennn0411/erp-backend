-- Import of the F01 / F26 spreadsheets: the ID a row had there, so importing a file again never creates it twice.
ALTER TABLE wf_tasks ADD COLUMN external_ref varchar(60);
CREATE UNIQUE INDEX ux_wf_tasks_external_ref ON wf_tasks (company_id, external_ref);

ALTER TABLE wf_questions ADD COLUMN external_ref varchar(60);
CREATE UNIQUE INDEX ux_wf_questions_external_ref ON wf_questions (product_id, external_ref);
