package com.afkir.workflow.engine.execution;

/**
 * What a worker hands back to the runner: the {@link StartedTaskRun} it ran and how it ended.
 */
public record Completion(StartedTaskRun started, Outcome outcome) {
}
