package com.afkir.workflow.app.workflow.dto;

import java.util.List;

public record WorkflowTaskResponse(
        String id,
        String type,
        List<String> dependsOn,
        boolean explicitDependencies
) {
}
