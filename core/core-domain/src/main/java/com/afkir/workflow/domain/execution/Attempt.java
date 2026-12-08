package com.afkir.workflow.domain.execution;

import java.time.Instant;
import java.util.Map;

/**
 * One go at carrying out a {@link TaskRun}, numbered in the order its Attempts started. It
 * keeps the inputs, outputs and error of this Attempt only. A PENDING Attempt is a planned
 * retry: it may not start before {@code earliestStartAt}.
 */
public record Attempt(
        int number,
        AttemptState state,
        Map<String, Object> inputs,
        Map<String, Object> outputs,
        String errorMessage,
        String errorCode,
        Instant earliestStartAt,
        Instant startedAt,
        Instant endedAt
) {

    public Attempt {
        if (number < 1) throw new IllegalArgumentException("number >= 1");
        if (state == null) throw new IllegalArgumentException("state required");
        inputs = inputs == null ? Map.of() : Map.copyOf(inputs);
        outputs = outputs == null ? Map.of() : Map.copyOf(outputs);
    }

    static Attempt planned(int number, Instant earliestStartAt) {
        return new Attempt(number, AttemptState.PENDING, Map.of(), Map.of(), null, null,
                earliestStartAt, null, null);
    }

    static Attempt running(int number) {
        return planned(number, null).started();
    }

    Attempt started() {
        return new Attempt(number, AttemptState.RUNNING, inputs, outputs, errorMessage, errorCode,
                earliestStartAt, Instant.now(), endedAt);
    }

    Attempt withInputs(Map<String, Object> resolvedInputs) {
        return new Attempt(number, state, resolvedInputs, outputs, errorMessage, errorCode,
                earliestStartAt, startedAt, endedAt);
    }

    Attempt withOutputs(Map<String, Object> outs) {
        return new Attempt(number, state, inputs, outs, errorMessage, errorCode,
                earliestStartAt, startedAt, endedAt);
    }

    Attempt succeeded(Map<String, Object> outs) {
        return new Attempt(number, AttemptState.SUCCESS, inputs, outs, null, null,
                earliestStartAt, startedAt, Instant.now());
    }

    Attempt failed(String code, String message) {
        return new Attempt(number, AttemptState.FAILED, inputs, outputs, message, code,
                earliestStartAt, startedAt, Instant.now());
    }
}
