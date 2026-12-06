package com.afkir.workflow.app.execution.dto;

import java.time.Instant;
import java.util.Map;

public record AttemptResponse(
        int number,
        String state,
        Map<String, Object> inputs,
        Map<String, Object> outputs,
        String errorMessage,
        String errorCode,
        Instant startedAt,
        Instant endedAt) {
}
