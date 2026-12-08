package com.afkir.workflow.domain.execution;

import com.afkir.workflow.domain.task.TaskId;

/**
 * The Task run whose failure ended a FAILED Execution: its Task id, which for a Child task run is
 * the child's own, the number of its last Attempt, and the maximum number of Attempts its Task's
 * retry policy allows, 1 without one or for a Child task run, which is never retried.
 */
public record FailureCause(TaskId taskId, int attempt, int maxAttempts) {
}
