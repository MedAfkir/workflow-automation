package com.afkir.workflow.domain.execution;

import com.afkir.workflow.domain.workflow.WorkflowId;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * One run of a Workflow. {@code failureCause} names the Task run whose failure ended it, as
 * {@link #failed} records it; null otherwise, including for an Execution that failed before it
 * was recorded.
 */
public record Execution(
        ExecutionId id,
        WorkflowId workflowId,
        UUID workflowRevisionId,
        ExecutionState state,
        String triggerType,
        UUID triggerId,
        Map<String, Object> inputs,
        Map<String, Object> outputs,
        String errorMessage,
        Instant startedAt,
        Instant endedAt,
        Instant createdAt,
        Instant waitUntil,
        FailureCause failureCause
) {
    public Execution {
        if (id == null || workflowId == null || workflowRevisionId == null) {
            throw new IllegalArgumentException("ids required");
        }
        if (state == null) state = ExecutionState.CREATED;
        if (triggerType == null) triggerType = "MANUAL";
        inputs = inputs == null ? Map.of() : Map.copyOf(inputs);
        outputs = outputs == null ? Map.of() : Map.copyOf(outputs);
    }

    public static Execution create(WorkflowId workflowId, UUID revisionId,
                                   String triggerType, UUID triggerId,
                                   Map<String, Object> inputs) {
        return new Execution(
                ExecutionId.generate(), workflowId, revisionId,
                ExecutionState.CREATED, triggerType, triggerId,
                inputs, null, null, null, null, Instant.now(),
                null, null
        );
    }

    public Execution withState(ExecutionState newState) {
        return new Execution(id, workflowId, workflowRevisionId, newState,
                triggerType, triggerId, inputs, outputs, errorMessage,
                startedAt, endedAt, createdAt, waitUntil, failureCause);
    }

    public Execution started() {
        return new Execution(id, workflowId, workflowRevisionId, ExecutionState.RUNNING,
                triggerType, triggerId, inputs, outputs, errorMessage,
                Instant.now(), endedAt, createdAt, waitUntil, failureCause);
    }

    public Execution succeeded(Map<String, Object> finalOutputs) {
        
        return new Execution(id, workflowId, workflowRevisionId, ExecutionState.SUCCESS,
                triggerType, triggerId, inputs, finalOutputs, null,
                startedAt, Instant.now(), createdAt, null, null);
    }

    public Execution failed(String errorMessage, FailureCause cause) {
        return new Execution(id, workflowId, workflowRevisionId, ExecutionState.FAILED,
                triggerType, triggerId, inputs, outputs, errorMessage,
                startedAt, Instant.now(), createdAt, null, cause);
    }

    public Execution suspended(Instant waitUntil) {
        return new Execution(id, workflowId, workflowRevisionId, ExecutionState.CREATED,
                triggerType, triggerId, inputs, outputs, errorMessage,
                startedAt, null, createdAt, waitUntil, null);
    }

    public Execution killRequested() {
        return new Execution(id, workflowId, workflowRevisionId, ExecutionState.KILLED,
                triggerType, triggerId, inputs, outputs, "Killed by user request",
                startedAt, Instant.now(), createdAt, null, null);
    }
}
