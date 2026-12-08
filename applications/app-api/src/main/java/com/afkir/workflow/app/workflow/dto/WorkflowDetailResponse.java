package com.afkir.workflow.app.workflow.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record WorkflowDetailResponse(
        UUID id,
        String namespace,
        String key,
        boolean enabled,
        int currentRevision,
        String sourceYaml,
        List<WorkflowTaskResponse> tasks,
        Instant createdAt,
        Instant updatedAt
) {
}
