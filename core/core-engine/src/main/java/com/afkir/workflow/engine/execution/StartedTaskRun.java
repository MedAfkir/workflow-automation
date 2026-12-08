package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.task.TaskDefinition;

/**
 * An immutable snapshot of one Task run the {@link ExecutionPlanner} started: the RUNNING
 * {@code taskRun} row, the {@code task} it runs, and the {@code context} it reads, taken
 * when it started. {@code hasAttemptsLeft} says that a retryable failure of this Attempt
 * plans the next one rather than ending the Task run; {@code failureTripsFailFast} says that
 * a failure ending the Task run trips FAIL_FAST. It is the only thing a worker receives from
 * the planner, so it may cross threads freely.
 */
public record StartedTaskRun(TaskRun taskRun, TaskDefinition task, ExecutionContext context,
                             boolean hasAttemptsLeft, boolean failureTripsFailFast) {

    /** Whether {@code outcome} plans the next Attempt rather than ending the Task run. */
    public boolean retries(Outcome outcome) {
        return outcome instanceof Outcome.Failed failed && failed.retryable() && hasAttemptsLeft;
    }

    /**
     * Whether {@code outcome}, once recorded, trips FAIL_FAST: a crash, or a failure that is
     * not retried, of a Task run whose failure trips it. Gives the planner's answer without
     * the planner, so a worker can ask.
     */
    public boolean tripsFailFast(Outcome outcome) {
        return failureTripsFailFast && !retries(outcome) && switch (outcome) {
            case Outcome.Failed _, Outcome.Crashed _ -> true;
            case Outcome.Succeeded _, Outcome.WaitUntil _, Outcome.Spawned _ -> false;
        };
    }
}
