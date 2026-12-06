package com.afkir.workflow.engine.execution;

import com.afkir.workflow.domain.execution.Execution;
import com.afkir.workflow.domain.execution.TaskRun;
import com.afkir.workflow.domain.execution.TaskRunRepository;
import com.afkir.workflow.domain.task.ErrorHandling;
import com.afkir.workflow.domain.task.TaskDefinition;
import com.afkir.workflow.domain.task.TaskId;
import com.afkir.workflow.domain.workflow.WorkflowRevision;

import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Keeps the record of the root Task runs of one Execution and works out what runs next and
 * how the Execution ends. It writes every root Task run it starts: RUNNING in
 * {@link #start}, how it ended in {@link #record}, and, for a Waiting one, SUCCESS in
 * {@link #ready} once its wake time has been reached. It reads the time from the given
 * {@link InstantSource} only.
 *
 * <p>Not thread-safe: one instance serves one call to the runner and is confined to the
 * runner thread. Call {@link #open} once before anything else. Workers only ever see the
 * immutable {@link StartedTaskRun} snapshots it hands out.
 */
public final class ExecutionPlanner {

    private enum State { PENDING, RUNNING, SUCCEEDED, FAILED, WAITING }

    private record WaitingTaskRun(TaskRun taskRun, Instant until) {}

    private final TaskRunRepository taskRuns;
    private final TaskRunSequence sequence;
    private final InstantSource clock;

    private Execution execution;
    private WorkflowRevision revision;
    private final List<TaskDefinition> tasks = new ArrayList<>();
    private final Map<TaskId, List<TaskId>> dependencies = new HashMap<>();
    private final Map<TaskId, State> states = new HashMap<>();
    private final Map<String, Object> outputs = new LinkedHashMap<>();
    private final Map<TaskId, WaitingTaskRun> waiting = new LinkedHashMap<>();
    private String failFastReason;

    public ExecutionPlanner(TaskRunRepository taskRuns, TaskRunSequence sequence, InstantSource clock) {
        this.taskRuns = taskRuns;
        this.sequence = sequence;
        this.clock = clock;
    }

    /**
     * Builds the DAG of the revision's Tasks and takes up the Task runs already saved for
     * the Execution: a SUCCESS Task run never runs again and its outputs feed its
     * dependents; a Waiting one keeps holding back its dependents until the wake time in its
     * outputs ({@code until}), and {@link #ready()} saves it as SUCCESS once that time has been
     * reached. A Waiting Task run without {@code until} is due at once. Any other Task runs
     * again.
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
            switch (row.state()) {
                case SUCCESS -> succeed(row);
                case WAITING -> holdBack(row, wakeTimeOf(row));
                default -> { }
            }
        }
    }

    /**
     * The Tasks that may start now, in declared order: not started yet, with every Task they
     * depend on SUCCESS. Empty once FAIL_FAST tripped: nothing new starts after it.
     *
     * <p>Not a pure read: it first saves as SUCCESS, with the same outputs, every Waiting Task
     * run whose wake time has been reached, so that its dependents may start.
     */
    public List<ScheduledStep> ready() {
        wakeDueTaskRuns();
        if (failFastReason != null) {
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
     * under that error handling, and a Wait holds back the Tasks that depend on it until its
     * wake time.
     */
    public void record(StartedTaskRun started, Outcome outcome) {
        var task = started.task();
        var ended = taskRuns.save(outcome.endedOn(started.taskRun()));
        switch (outcome) {
            case Outcome.Succeeded _ -> succeed(ended);
            case Outcome.Failed _, Outcome.Crashed _ -> {
                states.put(task.id(), State.FAILED);
                if (revision.definition().errorHandling() == ErrorHandling.FAIL_FAST
                        && !task.allowFailure()
                        && failFastReason == null) {
                    failFastReason = "Task " + task.id().value() + " failed: " + ended.errorMessage();
                }
            }
            case Outcome.WaitUntil wait -> holdBack(ended, wait.until());
        }
    }

    /**
     * When the runner must look at {@link #ready()} again even if no Task run completes: the
     * earliest wake time of the Waiting Task runs, which may already have passed. Empty when
     * no Task run is Waiting.
     */
    public Optional<Instant> nextWake() {
        return waiting.values().stream()
                .map(WaitingTaskRun::until)
                .min(Comparator.naturalOrder());
    }

    /**
     * How the Execution ends. Valid only when nothing is in flight and {@link #ready()} is
     * empty. In order: Failed if FAIL_FAST tripped; Suspended until the earliest wake time if
     * a Task run is Waiting; Failed if any Task run failed; Succeeded otherwise.
     */
    public Verdict verdict() {
        if (failFastReason != null) {
            return new Verdict.Failed(failFastReason);
        }
        var earliestWake = nextWake();
        if (earliestWake.isPresent()) {
            return new Verdict.Suspended(earliestWake.get());
        }
        if (states.containsValue(State.FAILED)) {
            return new Verdict.Failed("One or more tasks failed");
        }
        return new Verdict.Succeeded(outputs);
    }

    private void wakeDueTaskRuns() {
        var now = clock.instant();
        var due = waiting.values().stream()
                .filter(wait -> !wait.until().isAfter(now))
                .toList();
        for (var wait : due) {
            waiting.remove(wait.taskRun().taskId());
            succeed(taskRuns.save(wait.taskRun().succeeded(wait.taskRun().outputs())));
        }
    }

    private void succeed(TaskRun taskRun) {
        states.put(taskRun.taskId(), State.SUCCEEDED);
        outputs.put(taskRun.taskId().value(), taskRun.outputs());
    }

    private void holdBack(TaskRun taskRun, Instant until) {
        states.put(taskRun.taskId(), State.WAITING);
        waiting.put(taskRun.taskId(), new WaitingTaskRun(taskRun, until));
    }

    // A Waiting Task run saved by Wait 1.0.0 has no until; its Execution was suspended until
    // the latest wake time, so it is due when the Execution resumes.
    private static Instant wakeTimeOf(TaskRun row) {
        return row.outputs().get("until") instanceof String until ? Instant.parse(until) : Instant.EPOCH;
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
