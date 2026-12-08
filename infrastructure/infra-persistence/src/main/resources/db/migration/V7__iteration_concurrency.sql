-- How many Iterations of a ForEach run at a time, saved on its Task run when it starts its
-- Child task runs, so that they still do after the Execution resumes. NULL for any other
-- Task run, and for a ForEach's Task run saved before this column, whose Iterations then
-- run one at a time.
ALTER TABLE task_run ADD COLUMN iteration_concurrency INTEGER;
