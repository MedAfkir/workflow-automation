package com.afkir.workflow.domain.execution;

import com.afkir.workflow.domain.task.TaskDefinition;

import java.util.Map;

/**
 * What a Child task run runs, as its parent's Flowable task started it: the {@code task}
 * and the {@code context} it reads on top of the Execution's, such as a ForEach Iteration's
 * {@code value} and {@code index}.
 */
public record ChildTask(TaskDefinition task, Map<String, Object> context) {

    public ChildTask {
        if (task == null) {
            throw new IllegalArgumentException("task required");
        }
        context = context == null ? Map.of() : Map.copyOf(context);
    }
}
