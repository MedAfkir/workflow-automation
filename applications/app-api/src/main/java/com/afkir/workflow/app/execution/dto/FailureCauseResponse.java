package com.afkir.workflow.app.execution.dto;

public record FailureCauseResponse(
        String taskId,
        int attempt,
        int maxAttempts) {
}
