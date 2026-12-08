package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.FailureCause;

import java.time.Instant;
import java.util.Map;

/**
 * How an Execution ends once nothing is in flight and nothing is ready, as
 * {@link ExecutionPlanner#verdict()} decides it.
 */
public sealed interface Verdict {

    /** Every Task succeeded; {@code outputs} holds each Task's outputs by Task id. */
    record Succeeded(Map<String, Object> outputs) implements Verdict {
        public Succeeded {
            outputs = Map.copyOf(outputs);
        }
    }

    /** A failure counts; {@code cause} names the first Task run whose failure counts. */
    record Failed(String reason, FailureCause cause) implements Verdict {
    }

    /** The Execution waits and resumes on any instance at {@code until}. */
    record Suspended(Instant until) implements Verdict {
    }
}
