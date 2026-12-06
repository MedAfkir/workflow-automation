ALTER TABLE task_run_attempt ADD COLUMN earliest_start_at TIMESTAMPTZ;

ALTER TABLE task_run_attempt DROP CONSTRAINT chk_task_run_attempt_state;
ALTER TABLE task_run_attempt ADD CONSTRAINT chk_task_run_attempt_state CHECK (
    state IN ('PENDING', 'RUNNING', 'SUCCESS', 'FAILED')
);
