package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.task.TaskDefinition;

/**
 * An immutable snapshot of one Task run the {@link ExecutionPlanner} started: the RUNNING
 * {@code taskRun} row, the {@code task} it runs, and the {@code context} it reads, taken
 * when it started. It is the only thing a worker receives from the planner, so it may cross
 * threads freely.
 */
public record StartedTaskRun(TaskRun taskRun, TaskDefinition task, ExecutionContext context) {

    /**
     * The same Task run, carrying a later state of its row. A worker that retries hands back
     * the Task run with the Attempts it saved, so the planner records the Outcome on them.
     */
    public StartedTaskRun withTaskRun(TaskRun later) {
        return new StartedTaskRun(later, task, context);
    }
}
