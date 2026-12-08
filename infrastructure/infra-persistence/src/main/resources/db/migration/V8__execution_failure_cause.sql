-- The Task run whose failure ended a FAILED Execution: its Task id, the number of its last
-- Attempt and the maximum number of Attempts its retry policy allows. NULL for an Execution in
-- any other state, and for one that ended before these columns, which are not backfilled.
ALTER TABLE execution
    ADD COLUMN failure_task_id      VARCHAR(64),
    ADD COLUMN failure_attempt      INTEGER,
    ADD COLUMN failure_max_attempts INTEGER;
