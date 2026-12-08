package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.TaskRun;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * What one {@link StartedTaskRun} ended with, as a worker hands it back to the
 * {@link ExecutionPlanner}. Every Attempt the planner starts ends with exactly one Outcome,
 * including a worker that threw ({@link Crashed}).
 */
public sealed interface Outcome {

    /** The Task ran to completion; {@code outputs} feed the Tasks that depend on it. */
    record Succeeded(Map<String, Object> outputs, Map<String, Object> resolvedInputs)
            implements Outcome {
        public Succeeded {
            outputs = outputs == null ? Map.of() : Map.copyOf(outputs);
            resolvedInputs = resolvedInputs == null ? Map.of() : Map.copyOf(resolvedInputs);
        }
    }

    /**
     * The Task reported a failure. A {@code retryable} one is retried as the Task run's next
     * Attempt while its Task's retry policy has Attempts left.
     */
    record Failed(String code, String message, Map<String, Object> resolvedInputs, boolean retryable)
            implements Outcome {
        public Failed {
            resolvedInputs = resolvedInputs == null ? Map.of() : Map.copyOf(resolvedInputs);
        }
    }

    /** The Task holds back its dependents until {@code until}. */
    record WaitUntil(Instant until) implements Outcome {
    }

    /**
     * The Flowable task started {@code children}, saved as PENDING Child task runs of its Task
     * run, which stays RUNNING until they have all settled. A ForEach's children carry their
     * Iteration, of which at most {@code concurrency} run at a time (one when null); the
     * children of an If's or a Switch's branch run in order.
     */
    record Spawned(List<ScheduledStep> children, Integer concurrency) implements Outcome {
        public Spawned {
            children = List.copyOf(children);
        }
    }

    /** The worker threw instead of returning an Outcome. */
    record Crashed(Throwable cause) implements Outcome {
    }

    /**
     * The given RUNNING Task run, ended by this Outcome: SUCCESS, FAILED (with code
     * {@code UNEXPECTED_ERROR} for a crash) or Waiting with outputs {@code {until}}, the wake
     * time as an ISO-8601 instant in UTC. Spawning children does not end it: it is returned
     * as it is. Not saved.
     */
    default TaskRun endedOn(TaskRun taskRun) {
        return switch (this) {
            case Succeeded s -> taskRun.withInputs(s.resolvedInputs()).succeeded(s.outputs());
            case Failed f -> taskRun.withInputs(f.resolvedInputs()).failed(f.code(), f.message());
            case WaitUntil w -> taskRun.waiting(Map.of("until", w.until().toString()));
            case Spawned _ -> taskRun;
            case Crashed c -> taskRun.failed("UNEXPECTED_ERROR",
                    c.cause().getClass().getSimpleName() + ": " + c.cause().getMessage());
        };
    }
}
