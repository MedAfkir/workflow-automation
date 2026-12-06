CREATE TABLE task_run_attempt (
    task_run_id    UUID         NOT NULL,
    number         INTEGER      NOT NULL,
    state          VARCHAR(32)  NOT NULL,
    inputs         JSONB,
    outputs        JSONB,
    error_message  TEXT,
    error_code     VARCHAR(64),
    started_at     TIMESTAMPTZ,
    ended_at       TIMESTAMPTZ,
    CONSTRAINT pk_task_run_attempt PRIMARY KEY (task_run_id, number),
    CONSTRAINT fk_task_run_attempt_task_run
        FOREIGN KEY (task_run_id) REFERENCES task_run (id) ON DELETE CASCADE,
    CONSTRAINT chk_task_run_attempt_state CHECK (
        state IN ('RUNNING', 'SUCCESS', 'FAILED')
    ),
    CONSTRAINT chk_task_run_attempt_number_positive CHECK (number >= 1)
);

-- Until now a retry was a task_run row of its own, so every task_run that ran becomes the
-- single Attempt of its Task run and keeps its attempt number. A WAITING task_run's Attempt
-- ended when it started waiting.
INSERT INTO task_run_attempt (task_run_id, number, state, inputs, outputs,
                              error_message, error_code, started_at, ended_at)
SELECT id,
       attempt,
       CASE state WHEN 'WAITING' THEN 'SUCCESS' ELSE state END,
       inputs, outputs, error_message, error_code, started_at, ended_at
FROM task_run
WHERE state IN ('RUNNING', 'SUCCESS', 'FAILED', 'WAITING');

ALTER TABLE task_run DROP COLUMN attempt;
