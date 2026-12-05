package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.Execution;
import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.execution.TaskRunRepository;
import com.afkir.workflow.domain.task.ErrorHandling;
import com.afkir.workflow.domain.task.TaskDefinition;
import com.afkir.workflow.domain.task.TaskId;
import com.afkir.workflow.domain.workflow.WorkflowRevision;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Keeps the record of the root Task runs of one Execution and works out what runs next and
 * how the Execution ends. It writes every root Task run it starts: RUNNING in
 * {@link #start}, and the final state in {@link #record}.
 *
 * <p>Not thread-safe: one instance serves one call to the runner and is confined to the
 * runner thread. Call {@link #open} once before anything else. Workers only ever see the
 * immutable {@link StartedTaskRun} snapshots it hands out.
 */
public final class ExecutionPlanner {

    private enum State { PENDING, RUNNING, SUCCEEDED, FAILED, WAITING }

    private final TaskRunRepository taskRuns;
    private final TaskRunSequence sequence;

    private Execution execution;
    private WorkflowRevision revision;
    private final List<TaskDefinition> tasks = new ArrayList<>();
    private final Map<TaskId, List<TaskId>> dependencies = new HashMap<>();
    private final Map<TaskId, State> states = new HashMap<>();
    private final Map<String, Object> outputs = new LinkedHashMap<>();
    private String failFastReason;
    private Instant suspendUntil;

    public ExecutionPlanner(TaskRunRepository taskRuns, TaskRunSequence sequence) {
        this.taskRuns = taskRuns;
        this.sequence = sequence;
    }

    /**
     * Builds the DAG of the revision's Tasks and takes up the Task runs already saved for
     * the Execution: a SUCCESS Task run never runs again and its outputs feed its
     * dependents; a Waiting one is saved as SUCCESS and treated the same way. Any other Task
     * runs again.
     */
    public void open(Execution execution, WorkflowRevision revision, List<TaskRun> rows) {
        this.execution = execution;
        this.revision = revision;
        TaskId previous = null;
        for (var task : revision.definition().tasks()) {
            tasks.add(task);
            dependencies.put(task.id(), task.effectiveDependsOn(previous));
            states.put(task.id(), State.PENDING);
            previous = task.id();
        }
        for (var row : rows) {
            if (!row.isRoot() || !states.containsKey(row.taskId())) continue;
            var finished = switch (row.state()) {
                case SUCCESS -> row;
                case WAITING -> taskRuns.save(row.succeeded(Map.of()));
                default -> null;
            };
            if (finished != null) {
                states.put(row.taskId(), State.SUCCEEDED);
                outputs.put(row.taskId().value(), finished.outputs());
            }
        }
    }

    /**
     * The Tasks that may start now, in declared order: not started yet, with every Task they
     * depend on SUCCESS. Empty once FAIL_FAST tripped or a Task run is Waiting: nothing new
     * starts after either.
     */
    public List<ScheduledStep> ready() {
        if (failFastReason != null || suspendUntil != null) {
            return List.of();
        }
        return tasks.stream()
                .filter(task -> states.get(task.id()) == State.PENDING)
                .filter(task -> dependencies.get(task.id()).stream()
                        .allMatch(dependency -> states.get(dependency) == State.SUCCEEDED))
                .map(ScheduledStep::root)
                .toList();
    }

    /**
     * Saves a RUNNING Task run for a step {@link #ready()} returned and hands back its
     * snapshot, whose context holds the outputs of every Task finished so far.
     */
    public StartedTaskRun start(ScheduledStep step) {
        var task = step.taskDef();
        var taskRun = taskRuns.save(TaskRun.create(execution.id(), task.id(), task.type(),
                sequence.next(), Map.of()).started());
        states.put(task.id(), State.RUNNING);
        return new StartedTaskRun(taskRun, task, contextFor(taskRun, step));
    }

    /**
     * Saves how a started Task run ended, on the row {@code started} carries, and applies
     * its consequences: a failure of a Task that does not allow failure trips FAIL_FAST
     * under that error handling, and a Wait suspends the Execution once nothing is in flight.
     */
    public void record(StartedTaskRun started, Outcome outcome) {
        var task = started.task();
        var ended = taskRuns.save(outcome.endedOn(started.taskRun()));
        switch (outcome) {
            case Outcome.Succeeded succeeded -> {
                states.put(task.id(), State.SUCCEEDED);
                outputs.put(task.id().value(), succeeded.outputs());
            }
            case Outcome.Failed _, Outcome.Crashed _ -> {
                states.put(task.id(), State.FAILED);
                if (revision.definition().errorHandling() == ErrorHandling.FAIL_FAST
                        && !task.allowFailure()
                        && failFastReason == null) {
                    failFastReason = "Task " + task.id().value() + " failed: " + ended.errorMessage();
                }
            }
            case Outcome.WaitUntil wait -> {
                states.put(task.id(), State.WAITING);
                if (suspendUntil == null || wait.until().isAfter(suspendUntil)) {
                    suspendUntil = wait.until();
                }
            }
        }
    }

    /**
     * When the runner must look at {@link #ready()} again even if no Task run completes.
     * Always empty for now: a Waiting Task run suspends the whole Execution instead of
     * waking while other Task runs are in flight.
     */
    public Optional<Instant> nextWake() {
        return Optional.empty();
    }

    /**
     * How the Execution ends. Valid only when nothing is in flight and {@link #ready()} is
     * empty. In order: Failed if FAIL_FAST tripped; Suspended until the latest wake time if a
     * Task run is Waiting; Failed if any Task run failed; Succeeded otherwise.
     */
    public Verdict verdict() {
        if (failFastReason != null) {
            return new Verdict.Failed(failFastReason);
        }
        if (suspendUntil != null) {
            return new Verdict.Suspended(suspendUntil);
        }
        if (states.containsValue(State.FAILED)) {
            return new Verdict.Failed("One or more tasks failed");
        }
        return new Verdict.Succeeded(outputs);
    }

    private ExecutionContext contextFor(TaskRun taskRun, ScheduledStep step) {
        var definition = revision.definition();
        return new ExecutionContext(
                execution.id(),
                taskRun.id(),
                definition.namespaceKey().namespace(),
                definition.namespaceKey().key(),
                revision.revision(),
                Map.copyOf(outputs),
                Map.of(),
                execution.inputs(),
                step.contextOverrides());
    }
}
