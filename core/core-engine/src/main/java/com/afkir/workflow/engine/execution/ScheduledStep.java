package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.task.TaskDefinition;

import java.util.Map;
import java.util.UUID;

/**
 * A Task to run: a root Task, or a Child task run, with the context it reads on top of the
 * Execution's. {@code taskRunId} is the PENDING Child task run the planner saved for it; it is
 * null for a root Task, whose Task run is created when it starts, and for a child a Flowable
 * task asks for, which is not saved yet.
 */
public record ScheduledStep(
        TaskDefinition taskDef,
        UUID parentTaskRunId,
        Integer iteration,
        Map<String, Object> contextOverrides,
        UUID taskRunId
) {

    public ScheduledStep {
        if (taskDef == null) {
            throw new IllegalArgumentException("taskDef required");
        }
        contextOverrides = contextOverrides == null ? Map.of() : Map.copyOf(contextOverrides);
    }

    public boolean isRoot() {
        return parentTaskRunId == null;
    }

    public static ScheduledStep root(TaskDefinition taskDef) {
        return new ScheduledStep(taskDef, null, null, Map.of(), null);
    }

    public static ScheduledStep child(TaskDefinition taskDef,
                                      UUID parentTaskRunId,
                                      Integer iteration,
                                      Map<String, Object> contextOverrides) {
        return new ScheduledStep(taskDef, parentTaskRunId, iteration, contextOverrides, null);
    }

    /** Starts a saved PENDING Child task run with the Task and context saved on it. */
    public static ScheduledStep forChildTaskRun(TaskRun childTaskRun) {
        var childTask = childTaskRun.childTask();
        return new ScheduledStep(childTask.task(), childTaskRun.parentTaskRunId(), childTaskRun.iteration(),
                childTask.context(), childTaskRun.id());
    }
}
