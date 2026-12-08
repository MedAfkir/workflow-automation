package com.afkir.workflow.domain.task;

import java.util.List;

/**
 * A Task's resolved Dependencies. {@code declared} is false for an Implicit dependency, and true
 * when the Workflow gives the Task a {@code dependsOn} list, an empty one included.
 */
public record TaskDependencies(List<TaskId> dependsOn, boolean declared) {

    public TaskDependencies {
        dependsOn = List.copyOf(dependsOn);
    }
}
