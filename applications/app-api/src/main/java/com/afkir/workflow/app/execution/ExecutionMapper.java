package com.afkir.workflow.app.execution;

import com.afkir.workflow.app.execution.dto.AttemptResponse;
import com.afkir.workflow.app.execution.dto.ExecutionDetailResponse;
import com.afkir.workflow.app.execution.dto.ExecutionResponse;
import com.afkir.workflow.app.execution.dto.ExecutionSummaryResponse;
import com.afkir.workflow.app.execution.dto.FailureCauseResponse;
import com.afkir.workflow.app.execution.dto.TaskRunResponse;
import com.afkir.workflow.domain.execution.Attempt;
import com.afkir.workflow.domain.execution.Execution;
import com.afkir.workflow.domain.execution.ExecutionState;
import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.task.TaskDefinition;
import com.afkir.workflow.domain.task.TaskDependencies;
import com.afkir.workflow.domain.task.TaskId;
import com.afkir.workflow.domain.workflow.Workflow;
import com.afkir.workflow.domain.workflow.WorkflowDefinition;
import com.afkir.workflow.domain.workflow.WorkflowRevision;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ExecutionMapper {

    private ExecutionMapper() {
    }

    public static ExecutionDetailResponse toDetail(
            Execution exec,
            List<TaskRun> taskRuns,
            Workflow workflow,
            WorkflowRevision revision) {
        var execResponse = toResponse(exec, workflow, revision);
        var ctx = TaskDefinitionLookup.from(revision.definition());
        var taskRunResponses = taskRuns.stream()
                .map(r -> toResponse(r, ctx))
                .toList();
        return new ExecutionDetailResponse(execResponse, taskRunResponses);
    }

    public static ExecutionResponse toResponse(
            Execution e, Workflow workflow, WorkflowRevision revision) {
        return new ExecutionResponse(
                e.id().value(),
                e.workflowId().value(),
                e.workflowRevisionId(),
                workflow.namespaceKey().key(),
                workflow.namespaceKey().namespace(),
                revision.revision(),
                e.state().name(),
                e.triggerType(),
                e.triggerId(),
                e.inputs(),
                e.outputs(),
                e.errorMessage(),
                e.startedAt(),
                e.endedAt(),
                e.createdAt());
    }

    public static ExecutionSummaryResponse toSummary(
            Execution e, Workflow workflow, WorkflowRevision revision) {
        return new ExecutionSummaryResponse(
                e.id().value(),
                e.workflowId().value(),
                workflow.namespaceKey().key(),
                workflow.namespaceKey().namespace(),
                revision.revision(),
                e.state().name(),
                e.triggerType(),
                e.triggerId(),
                e.errorMessage(),
                e.startedAt(),
                e.endedAt(),
                e.createdAt(),
                failureCauseOf(e),
                resumesAtOf(e));
    }

    /** Only a Suspended execution is due to resume: one that resumed keeps its past wait-until time. */
    private static Instant resumesAtOf(Execution e) {
        return e.state() == ExecutionState.CREATED ? e.waitUntil() : null;
    }

    private static FailureCauseResponse failureCauseOf(Execution e) {
        var cause = e.failureCause();
        return e.state() != ExecutionState.FAILED || cause == null
                ? null
                : new FailureCauseResponse(cause.taskId().value(), cause.attempt(), cause.maxAttempts());
    }

    public static TaskRunResponse toResponse(TaskRun r, TaskDefinitionLookup ctx) {
        var def = ctx.byTaskId.get(r.taskId().value());
        int maxAttempts = def != null && def.retryPolicy() != null
                ? def.retryPolicy().maxAttempts()
                : 1;

        var dependencies = ctx.dependencies.get(r.taskId());
        List<String> dependsOn = dependencies == null
                ? List.of()
                : dependencies.dependsOn().stream().map(TaskId::value).toList();
        boolean explicit = dependencies != null && dependencies.declared();

        return new TaskRunResponse(
                r.id(),
                r.taskId().value(),
                r.taskType(),
                r.sequence(),
                r.state().name(),
                r.latestAttemptNumber(),
                maxAttempts,
                r.parentTaskRunId(),
                r.iteration(),
                dependsOn,
                explicit,
                r.inputs(),
                r.outputs(),
                r.errorMessage(),
                r.errorCode(),
                r.startedAt(),
                r.endedAt(),
                r.attempts().stream().map(ExecutionMapper::toResponse).toList());
    }

    private static AttemptResponse toResponse(Attempt a) {
        return new AttemptResponse(
                a.number(),
                a.state().name(),
                a.inputs(),
                a.outputs(),
                a.errorMessage(),
                a.errorCode(),
                a.earliestStartAt(),
                a.startedAt(),
                a.endedAt());
    }

    public record TaskDefinitionLookup(
            Map<String, TaskDefinition> byTaskId,
            Map<TaskId, TaskDependencies> dependencies) {

        public static TaskDefinitionLookup from(WorkflowDefinition definition) {
            var byTaskId = new HashMap<String, TaskDefinition>(definition.tasks().size());
            for (var t : definition.tasks()) {
                byTaskId.put(t.id().value(), t);
            }
            return new TaskDefinitionLookup(byTaskId, definition.dependencies());
        }
    }
}
