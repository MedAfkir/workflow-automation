-- What a Child task run runs, saved with it when its parent starts it, so that it can still
-- start after the Execution resumes: {id, type, config, context}. NULL for a root Task run,
-- whose Task is in the Workflow revision.
ALTER TABLE task_run ADD COLUMN child_task JSONB;
