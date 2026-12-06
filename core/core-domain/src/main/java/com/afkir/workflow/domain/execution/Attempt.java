package com.afkir.workflow.domain.execution;

import java.time.Instant;
import java.util.Map;

/**
 * One go at carrying out a {@link TaskRun}, numbered in the order its Attempts started. It
 * keeps the inputs, outputs and error of this Attempt only.
 */
public record Attempt(
        int number,
        AttemptState state,
        Map<String, Object> inputs,
        Map<String, Object> outputs,
        String errorMessage,
        String errorCode,
        Instant startedAt,
        Instant endedAt
) {

    public Attempt {
        if (number < 1) throw new IllegalArgumentException("number >= 1");
        if (state == null) throw new IllegalArgumentException("state required");
        inputs = inputs == null ? Map.of() : Map.copyOf(inputs);
        outputs = outputs == null ? Map.of() : Map.copyOf(outputs);
    }

    static Attempt running(int number) {
        return new Attempt(number, AttemptState.RUNNING, Map.of(), Map.of(), null, null,
                Instant.now(), null);
    }

    Attempt withInputs(Map<String, Object> resolvedInputs) {
        return new Attempt(number, state, resolvedInputs, outputs, errorMessage, errorCode,
                startedAt, endedAt);
    }

    Attempt succeeded(Map<String, Object> outs) {
        return new Attempt(number, AttemptState.SUCCESS, inputs, outs, null, null,
                startedAt, Instant.now());
    }

    Attempt failed(String code, String message) {
        return new Attempt(number, AttemptState.FAILED, inputs, outputs, message, code,
                startedAt, Instant.now());
    }
}
