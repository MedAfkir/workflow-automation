package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.Execution;
import com.afkir.workflow.domain.namespace.NamespaceKey;
import com.afkir.workflow.domain.task.ErrorHandling;
import com.afkir.workflow.domain.task.RetryPolicy;
import com.afkir.workflow.domain.task.TaskDefinition;
import com.afkir.workflow.domain.task.TaskId;
import com.afkir.workflow.domain.workflow.Concurrency;
import com.afkir.workflow.domain.workflow.WorkflowDefinition;
import com.afkir.workflow.domain.workflow.WorkflowId;
import com.afkir.workflow.domain.workflow.WorkflowRevision;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class WorkflowFixtures {

    static final String NOOP = "test.Noop";

    private WorkflowFixtures() {
    }

    static TaskDefinition task(String id) {
        return task(id, NOOP, Map.of());
    }

    static TaskDefinition task(String id, String type, Map<String, Object> config) {
        return TaskDefinition.of(new TaskId(id), type, config, null, null);
    }

    static TaskDefinition dependingOn(TaskDefinition task, String... dependencies) {
        var dependsOn = Arrays.stream(dependencies).map(TaskId::new).toList();
        return new TaskDefinition(task.id(), task.type(), task.config(), task.retryPolicy(),
                task.timeout(), dependsOn, task.onError(), task.allowFailure());
    }

    static TaskDefinition retrying(TaskDefinition task, int maxAttempts) {
        var policy = new RetryPolicy(RetryPolicy.BackoffType.CONSTANT, "PT0.05S", "PT1S", maxAttempts, 0);
        return new TaskDefinition(task.id(), task.type(), task.config(), policy,
                task.timeout(), task.dependsOn(), task.onError(), task.allowFailure());
    }

    static TaskDefinition allowingFailure(TaskDefinition task) {
        return new TaskDefinition(task.id(), task.type(), task.config(), task.retryPolicy(),
                task.timeout(), task.dependsOn(), task.onError(), true);
    }

    static WorkflowRevision revision(TaskDefinition... tasks) {
        return revision(ErrorHandling.FAIL_FAST, null, tasks);
    }

    static WorkflowRevision revision(ErrorHandling errorHandling, Integer concurrencyMax,
                                     TaskDefinition... tasks) {
        var definition = new WorkflowDefinition(
                new NamespaceKey("test", "wf"), "test workflow", Map.of(), Map.of(),
                List.of(tasks), List.of(), List.of(),
                errorHandling, new Concurrency(concurrencyMax));
        return new WorkflowRevision(UUID.randomUUID(), WorkflowId.generate(), 1,
                "yaml: not used", definition, "hash", Instant.now());
    }

    static Execution execution(WorkflowRevision revision) {
        return Execution.create(revision.workflowId(), revision.id(), "MANUAL", null, Map.of());
    }

    static ExecutionContext contextFor(Execution execution, UUID taskRunId) {
        return new ExecutionContext(execution.id(), taskRunId, "test", "wf", 1,
                Map.of(), Map.of(), execution.inputs(), Map.of());
    }
}
