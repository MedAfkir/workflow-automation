package com.afkir.workflow.engine.execution;

/**
 * What a worker hands back to the runner for one {@link StartedTaskRun}: how it ended, and
 * the StartedTaskRun with the Attempts the worker saved, which the Outcome is recorded on.
 */
public record Completion(StartedTaskRun started, Outcome outcome) {
}
