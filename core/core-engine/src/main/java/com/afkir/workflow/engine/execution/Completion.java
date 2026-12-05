package com.afkir.workflow.engine.execution;

/**
 * What a worker hands back to the runner for one {@link Started} Task run: how it ended,
 * and the Started of its last Attempt, which is the row the Outcome is recorded on.
 */
public record Completion(Started started, Outcome outcome) {
}
