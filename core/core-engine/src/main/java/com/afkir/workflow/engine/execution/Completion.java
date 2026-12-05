package com.afkir.workflow.engine.execution;

/**
 * What a worker hands back to the runner for one {@link StartedTaskRun}: how it ended,
 * and the StartedTaskRun of its last Attempt, which is the row the Outcome is recorded on.
 */
public record Completion(StartedTaskRun started, Outcome outcome) {
}
