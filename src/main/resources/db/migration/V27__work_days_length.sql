-- The names of five or more work days did not fit, so no company could save its working hours.
ALTER TABLE work_schedules ALTER COLUMN work_days TYPE varchar(60);
