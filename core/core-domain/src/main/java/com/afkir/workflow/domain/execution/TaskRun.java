package com.afkir.workflow.domain.execution;

import com.afkir.workflow.domain.task.TaskId;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * One run of a Task within an Execution. It holds its {@link Attempt}s in order, the last of
 * them possibly a planned one that has not started; a retry is a new Attempt of the same
 * Task run. Its own state, inputs, outputs and error are those of the Task run as a whole,
 * which its dependents read. A Child task run carries the {@link ChildTask} it runs, saved
 * when its parent started it; {@code childTask} is null for a root Task run, whose Task is
 * in the Workflow. A ForEach's Task run that started Child task runs holds how many of its
 * Iterations run at a time, {@code iterationConcurrency}; it is null for any other Task run,
 * and for a ForEach's Task run saved before it was recorded.
 */
public record TaskRun(
        UUID id,
        ExecutionId executionId,
        TaskId taskId,
        String taskType,
        UUID parentTaskRunId,
        Integer iteration,
        ChildTask childTask,
        Integer iterationConcurrency,
        int sequence,
        TaskRunState state,
        Map<String, Object> inputs,
        Map<String, Object> outputs,
        String errorMessage,
        String errorCode,
        Instant startedAt,
        Instant endedAt,
        Instant createdAt,
        List<Attempt> attempts
) {

    private static final String CANCELLED = "CANCELLED";

    public TaskRun {
        if (id == null || executionId == null || taskId == null) {
            throw new IllegalArgumentException("ids required");
        }
        if (state == null) state = TaskRunState.PENDING;
        inputs = inputs == null ? Map.of() : Map.copyOf(inputs);
        outputs = outputs == null ? Map.of() : Map.copyOf(outputs);
        attempts = attempts == null ? List.of() : List.copyOf(attempts);
    }

    public boolean isRoot() {
        return parentTaskRunId == null;
    }

    /** The number of its latest Attempt; 0 before its first Attempt starts. */
    public int latestAttemptNumber() {
        return attempts.isEmpty() ? 0 : attempts.getLast().number();
    }

    /** Its next Attempt, planned as PENDING and not started yet, if there is one. */
    public Optional<Attempt> plannedAttempt() {
        return attempts.isEmpty() || attempts.getLast().state() != AttemptState.PENDING
                ? Optional.empty()
                : Optional.of(attempts.getLast());
    }

    public static TaskRun create(ExecutionId execId, TaskId taskId, String taskType,
                                 int sequence, Map<String, Object> inputs) {
        return new TaskRun(
                UUID.randomUUID(), execId, taskId, taskType,
                null, null, null, null,
                sequence, TaskRunState.PENDING,
                inputs, null, null, null,
                null, null, Instant.now(), List.of()
        );
    }

    /** A PENDING Child task run of the Task run {@code parentTaskRunId}, which runs {@code childTask}. */
    public static TaskRun createChild(ExecutionId execId, UUID parentTaskRunId, Integer iteration,
                                      int sequence, ChildTask childTask) {
        return new TaskRun(
                UUID.randomUUID(), execId, childTask.task().id(), childTask.task().type(),
                parentTaskRunId, iteration, childTask, null,
                sequence, TaskRunState.PENDING,
                Map.of(), null, null, null,
                null, null, Instant.now(), List.of()
        );
    }

    // A task_run is created before its config is templated, so the engine
    // attaches the resolved inputs here, right before its Attempt ends.
    // The transitions below carry inputs forward unchanged.
    public TaskRun withInputs(Map<String, Object> resolvedInputs) {
        return new TaskRun(id, executionId, taskId, taskType,
                parentTaskRunId, iteration, childTask, iterationConcurrency,
                sequence, state,
                resolvedInputs, outputs, errorMessage, errorCode,
                startedAt, endedAt, createdAt,
                withRunningAttempt(attempt -> attempt.withInputs(resolvedInputs)));
    }

    /**
     * Sets the outputs of the Task run and of its running Attempt, which a transition that
     * takes no outputs, such as {@link #failed}, carries forward.
     */
    public TaskRun withOutputs(Map<String, Object> outs) {
        return new TaskRun(id, executionId, taskId, taskType,
                parentTaskRunId, iteration, childTask, iterationConcurrency,
                sequence, state,
                inputs, outs, errorMessage, errorCode,
                startedAt, endedAt, createdAt,
                withRunningAttempt(attempt -> attempt.withOutputs(outs)));
    }

    /**
     * Sets how many Iterations of the Child task runs it started run at a time; null when they
     * are not a ForEach's, such as the branch an If or a Switch took.
     */
    public TaskRun withIterationConcurrency(Integer concurrency) {
        return new TaskRun(id, executionId, taskId, taskType,
                parentTaskRunId, iteration, childTask, concurrency,
                sequence, state,
                inputs, outputs, errorMessage, errorCode,
                startedAt, endedAt, createdAt,
                attempts);
    }

    /**
     * Starts its next Attempt: the planned one if there is one, otherwise a new one. The Task
     * run is RUNNING from its first Attempt on and keeps the start time of that first Attempt.
     */
    public TaskRun started() {
        var next = new ArrayList<>(attempts);
        if (plannedAttempt().isPresent()) {
            next.set(next.size() - 1, next.getLast().started());
        } else {
            next.add(Attempt.running(latestAttemptNumber() + 1));
        }
        return new TaskRun(id, executionId, taskId, taskType,
                parentTaskRunId, iteration, childTask, iterationConcurrency,
                sequence, TaskRunState.RUNNING,
                inputs, outputs, errorMessage, errorCode,
                startedAt == null ? Instant.now() : startedAt, endedAt, createdAt,
                next);
    }

    /**
     * Ends its running Attempt as FAILED. The Task run stays RUNNING: another Attempt follows.
     */
    public TaskRun attemptFailed(String errorCode, String errorMessage) {
        return new TaskRun(id, executionId, taskId, taskType,
                parentTaskRunId, iteration, childTask, iterationConcurrency,
                sequence, state,
                inputs, outputs, this.errorMessage, this.errorCode,
                startedAt, endedAt, createdAt,
                withRunningAttempt(attempt -> attempt.failed(errorCode, errorMessage)));
    }

    /** Plans its next Attempt as PENDING, to start no earlier than {@code earliestStartAt}. */
    public TaskRun nextAttemptPlanned(Instant earliestStartAt) {
        var next = new ArrayList<>(attempts);
        next.add(Attempt.planned(latestAttemptNumber() + 1, earliestStartAt));
        return new TaskRun(id, executionId, taskId, taskType,
                parentTaskRunId, iteration, childTask, iterationConcurrency,
                sequence, state,
                inputs, outputs, errorMessage, errorCode,
                startedAt, endedAt, createdAt,
                next);
    }

    public TaskRun succeeded(Map<String, Object> outs) {
        return new TaskRun(id, executionId, taskId, taskType,
                parentTaskRunId, iteration, childTask, iterationConcurrency,
                sequence, TaskRunState.SUCCESS,
                inputs, outs, null, null,
                startedAt, Instant.now(), createdAt,
                withRunningAttempt(attempt -> attempt.succeeded(outs)));
    }

    public TaskRun failed(String errorCode, String errorMessage) {
        return new TaskRun(id, executionId, taskId, taskType,
                parentTaskRunId, iteration, childTask, iterationConcurrency,
                sequence, TaskRunState.FAILED,
                inputs, outputs, errorMessage, errorCode,
                startedAt, Instant.now(), createdAt,
                withRunningAttempt(attempt -> attempt.failed(errorCode, errorMessage)));
    }

    /**
     * Ends the Task run as FAILED with code CANCELLED. Its planned Attempt, which will never
     * start, is dropped; a running Attempt ends FAILED with the same error.
     */
    public TaskRun cancelled(String errorMessage) {
        var kept = plannedAttempt().isPresent() ? attempts.subList(0, attempts.size() - 1) : attempts;
        return new TaskRun(id, executionId, taskId, taskType,
                parentTaskRunId, iteration, childTask, iterationConcurrency,
                sequence, state,
                inputs, outputs, this.errorMessage, this.errorCode,
                startedAt, endedAt, createdAt,
                kept).failed(CANCELLED, errorMessage);
    }

    /** Whether it ended as a Cancelled task run, as {@link #cancelled} ends it. */
    public boolean isCancelled() {
        return state == TaskRunState.FAILED && CANCELLED.equals(errorCode);
    }

    /** Marks a Task run that never started as SKIPPED: it will not run. */
    public TaskRun skipped() {
        return new TaskRun(id, executionId, taskId, taskType,
                parentTaskRunId, iteration, childTask, iterationConcurrency,
                sequence, TaskRunState.SKIPPED,
                inputs, outputs, errorMessage, errorCode,
                startedAt, endedAt, createdAt,
                attempts);
    }

    /** The Task run waits until a wake time; its running Attempt ended with {@code outs}. */
    public TaskRun waiting(Map<String, Object> outs) {
        return new TaskRun(id, executionId, taskId, taskType,
                parentTaskRunId, iteration, childTask, iterationConcurrency,
                sequence, TaskRunState.WAITING,
                inputs, outs, null, null,
                startedAt, Instant.now(), createdAt,
                withRunningAttempt(attempt -> attempt.succeeded(outs)));
    }

    private List<Attempt> withRunningAttempt(UnaryOperator<Attempt> change) {
        if (attempts.isEmpty() || attempts.getLast().state() != AttemptState.RUNNING) {
            return attempts;
        }
        var changed = new ArrayList<>(attempts);
        changed.set(changed.size() - 1, change.apply(attempts.getLast()));
        return changed;
    }
}
